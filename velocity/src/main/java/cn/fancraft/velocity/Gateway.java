package cn.fancraft.velocity;

import java.net.BindException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import com.velocitypowered.api.proxy.ProxyServer;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.slf4j.Logger;
import static cn.fancraft.protocol.Wire.*;

/** Loopback listener. Terminate WSS on the same machine for remote nodes. */
final class Gateway extends WebSocketServer {
    private Catalog config;
    private final ProxyServer proxy;
    private final Logger log;
    private volatile boolean started;
    private volatile long bindFailedAt = Long.MIN_VALUE;
    private final Map<String,Peer> peers=new HashMap<>();
    private record Receipt(long time,Result result) {}
    private final ArrayDeque<Receipt> receipts=new ArrayDeque<>();
    private static final class Peer {
        final WebSocket socket;
        Node node;
        final UUID generation=UUID.randomUUID();
        long received,sent,seen=System.currentTimeMillis();
        Peer(WebSocket socket,Node node) { this.socket=socket; this.node=node; }
    }
    Gateway(Catalog config,ProxyServer proxy,Logger log) {
        super(new InetSocketAddress("127.0.0.1",config.port()),1,List.of(draft()));
        this.config=config;
        this.proxy=proxy;
        this.log=log;
        // A fast Linux restart can leave the previous lobby connection in TIME_WAIT.
        if (System.getProperty("os.name").equals("Linux")) setReuseAddr(true);
        setConnectionLostTimeout(15);
    }
    @Override public synchronized void onOpen(WebSocket socket,ClientHandshake h) {
        var key=h.getFieldValue("Fcl-Node");
        var node=config.nodes().get(key);
        if (node==null || node.token==null || !node.role.equals(h.getFieldValue("Fcl-Role")) ||
                !MessageDigest.isEqual(("Bearer "+node.token).getBytes(StandardCharsets.UTF_8),
                        h.getFieldValue("Authorization").getBytes(StandardCharsets.UTF_8))) {
            log.warn("CONTROL rejected authentication");
            socket.close(1008);
            return;
        }
        if (!"1".equals(h.getFieldValue("Fcl-Version"))) {
            if (!peers.containsKey(key)) node.disconnect(Link.INCOMPATIBLE);
            log.warn("CONTROL incompatible protocol {}",key);
            socket.close(1002);
            return;
        }
        var peer=new Peer(socket,node);
        var old=peers.put(key,peer);
        if (old!=null) old.socket.close(1000);
        node.disconnect(Link.MISSING);
        socket.setAttachment(peer);
        log.info("CONTROL authenticated {}",key);
    }
    @Override public synchronized void onMessage(WebSocket socket,String data) {
        Peer peer=socket.getAttachment();
        if (!current(peer) || data.length()>1024) { socket.close(1008); return; }
        try {
            Beat beat=decode(data,Beat.class);
            long now=System.currentTimeMillis();
            if (!fresh(beat.time(),now,TTL) || beat.seq()<=peer.received ||
                    peer.received>0 && now-peer.seen<500 ||
                    peer.node.role.equals("lobby") && beat.metrics()!=null) throw new IllegalArgumentException();
            boolean first=peer.received==0;
            peer.seen=now;
            peer.received=beat.seq();
            peer.node.report(beat);
            send(peer,null);
            // Replay only receipts, never commands. The lobby matches outstanding request IDs.
            if (first && peer.node.config.id().equals(config.lobby()))
                for (var item:receipts) if (now-item.time()<13000) send(peer,item.result());
        } catch (RuntimeException bad) { socket.close(1008); }
    }
    private boolean current(Peer peer) {
        return peer!=null && peers.get(peer.node.config.id())==peer && peer.socket.isOpen();
    }
    @Override public synchronized void onClose(WebSocket socket,int code,String reason,boolean remote) {
        Peer peer=socket.getAttachment();
        if (peer!=null && peers.remove(peer.node.config.id(),peer)) {
            peer.node.disconnect(Link.MISSING);
            log.warn("CONTROL disconnected {}",peer.node.config.id());
        }
    }
    @Override public void onStart() {
        started=true;
        log.info("CONTROL ready 127.0.0.1:{}",getPort());
    }
    @Override public void onError(WebSocket socket,Exception error) {
        if (!started && socket==null && error instanceof BindException) bindFailedAt=System.nanoTime();
        log.warn("CONTROL error {}",error.getClass().getSimpleName());
    }
    boolean retryDue(long nowNanos) {
        long failed=bindFailedAt;
        return !started && failed!=Long.MIN_VALUE && nowNanos-failed>=5_000_000_000L;
    }
    synchronized boolean valid(String key,UUID generation) {
        Peer p=peers.get(key);
        return current(p) && p.received>0 && p.generation.equals(generation) && fresh(p.seen,System.currentTimeMillis(),TTL);
    }
    synchronized void reconfigure(Catalog next) {
        for (var n:next.nodes().values()) {
            var old=config.nodes().get(n.config.id());
            if (old!=null) n.inherit(old);
        }
        config=next;
        for (var peer:List.copyOf(peers.values())) {
            String key=peer.node.config.id();
            var n=next.nodes().get(key);
            if (n==null || !n.canKeep(peer.node)) {
                peers.remove(key);
                peer.socket.close(1000);
            } else {
                peer.node=n;
                if (peer.received>0 && n.role.equals("lobby")) send(peer,null);
            }
        }
    }
    synchronized void chat(Relay relay,java.util.function.Predicate<com.velocitypowered.api.proxy.Player> allowed) {
        long now=System.currentTimeMillis();
        for (var peer:List.copyOf(peers.values())) {
            String id=peer.node.config.id();
            if (peer.node.role.equals("lobby") && config.chatServers().contains(id) && valid(id,peer.generation)) {
                var server=proxy.getServer(id).orElse(null);
                if (server==null) continue;
                var viewers=new HashSet<UUID>();
                for (var p:server.getPlayersConnected()) if (p.hasPermission("fcl.chat.global") && allowed.test(p)) viewers.add(p.getUniqueId());
                if (viewers.isEmpty()) continue;
                var filtered=new Relay(relay.sender(),relay.name(),relay.server(),relay.text(),viewers);
                try { peer.socket.send(encode(new Update(++peer.sent,now,null,null,filtered))); }
                catch (RuntimeException error) { peer.socket.close(1011); }
            }
        }
    }
    synchronized void result(String key,Result result) {
        Peer p=peers.get(key);
        if (receipts.size()>=128) receipts.removeFirst();
        receipts.addLast(new Receipt(System.currentTimeMillis(),result));
        if (current(p)) send(p,result);
    }
    synchronized void sweep() {
        long now=System.currentTimeMillis();
        while (!receipts.isEmpty() && now-receipts.getFirst().time()>13000) receipts.removeFirst();
        for (var p:List.copyOf(peers.values())) if (now-p.seen>TTL) p.socket.close(1008);
    }
    private Map<UUID,Set<String>> roles(String lobby) {
        if (config.permissionGroups().isEmpty()) return Map.of();
        var result=new HashMap<UUID,Set<String>>();
        var server=proxy.getServer(lobby).orElse(null);
        if (server==null) return Map.of();
        for (var player:server.getPlayersConnected()) {
            if (player.getCurrentServer().filter(c->c.getServer().equals(server)).isEmpty()) continue;
            var granted=new HashSet<String>();
            for (String group:config.permissionGroups())
                if (player.hasPermission("fcl.group."+group)) granted.add(group);
            if (!granted.isEmpty()) result.put(player.getUniqueId(),granted);
            if (result.size()>50) return Map.of();
        }
        return result;
    }
    private void send(Peer p,Result result) {
        long now=System.currentTimeMillis();
        Directory directory=null;
        if (p.node.role.equals("lobby") && result==null) {
            var list=config.nodes().values().stream().filter(n -> n.config.visible())
                    .sorted(Comparator.comparingInt(n -> n.config.order())).map(n -> n.view(now)).toList();
            try { directory=new Directory(p.generation,proxy.getPlayerCount(),list,roles(p.node.config.id())); }
            catch (RuntimeException error) {
                log.warn("CONTROL permission snapshot unavailable");
                directory=new Directory(p.generation,proxy.getPlayerCount(),list);
            }
        }
        try { p.socket.send(encode(new Update(++p.sent,now,directory,result))); }
        catch (RuntimeException e) { p.socket.close(1011); }
    }
}
