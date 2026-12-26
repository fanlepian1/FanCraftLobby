package cn.fancraft.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.*;
import com.velocitypowered.api.event.player.*;
import com.velocitypowered.api.event.proxy.*;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.*;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.slf4j.Logger;
import static cn.fancraft.protocol.Wire.*;

public final class FanCraftVelocity {
    private static final MinecraftChannelIdentifier CHANNEL_ID=MinecraftChannelIdentifier.from(CHANNEL);
    private static final MinecraftChannelIdentifier CHAT_ID=MinecraftChannelIdentifier.from(CHAT_CHANNEL);
    private static final MinecraftChannelIdentifier GROUP_ID=MinecraftChannelIdentifier.from("fancraft:group");
    private static final MinecraftChannelIdentifier SOCIAL_ID=MinecraftChannelIdentifier.from(SOCIAL_CHANNEL);
    private NetworkSocial social;
    private ClientProtocol protocol;
    private record Attempt(Request request,String destination) {}
    private record Recent(long time,String text) {}
    private final Map<Player,Recent> chatCooldown=new HashMap<>();
    private final ProxyServer proxy;
    private final Logger log;
    private final Path path;
    private final Map<Player,Attempt> pending=new ConcurrentHashMap<>();
    private final Map<Player,Long> cooldown=new ConcurrentHashMap<>();
    private final Map<UUID,Long> seen=new ConcurrentHashMap<>();
    private final Map<Player,Wait> waiting=new ConcurrentHashMap<>();
    private final Map<Player,Set<String>> tried=new ConcurrentHashMap<>();
    private final Set<Player> moving=ConcurrentHashMap.newKeySet();
    private volatile Catalog config;
    private volatile Gateway gateway;
    private boolean stopping;
    private record Wait(long start,BossBar bar) {}
    @Inject public FanCraftVelocity(ProxyServer proxy,Logger log,@DataDirectory Path path) {
        this.proxy=proxy;
        this.log=log;
        this.path=path;
    }
    @Subscribe public void init(ProxyInitializeEvent event) throws Exception {
        var catalog=Catalog.load(proxy,path);
        protocol=ClientProtocol.detect(proxy,log);
        gateway=new Gateway(catalog,proxy,log);
        config=catalog;
        social=new NetworkSocial(proxy,()->gateway,()->config,this::accept);
        proxy.getChannelRegistrar().register(CHANNEL_ID);
        proxy.getChannelRegistrar().register(CHAT_ID,GROUP_ID,SOCIAL_ID);
        gateway.start();
        proxy.getScheduler().buildTask(this,this::probe).repeat(5,TimeUnit.SECONDS).schedule();
        proxy.getScheduler().buildTask(this,this::tick).repeat(1,TimeUnit.SECONDS).schedule();
        var commands=proxy.getCommandManager();
        commands.register(commands.metaBuilder("fclnet").plugin(this).build(),(SimpleCommand)i -> {
            if (i.source() instanceof com.velocitypowered.api.proxy.ConsoleCommandSource)
                manage(i.arguments().length==1?i.arguments()[0]:"status");
        });
        for (String cmd:List.of("fclmsg","fclreply","fclignore","fclunignore","fclprivacy","fclnotice"))
            commands.register(commands.metaBuilder(cmd).plugin(this).build(),(SimpleCommand)i -> {
                if (i.source() instanceof Player p) social.execute(cmd,p,i.arguments());
            });
        commands.register(commands.metaBuilder("fclglobal").plugin(this).build(),
                (SimpleCommand)i -> {
                    if (!(i.source() instanceof Player p)) return;
                    var connection=p.getCurrentServer().orElse(null);
                    if (connection==null) return;
                    var id=name(connection.getServer());
                    var node=config.nodes().get(id);
                    if (node!=null && node.role.equals("bridge")) relay(p,id,String.join(" ",i.arguments()));
                    else p.sendMessage(Component.text("请在大厅使用 /global 消息"));
                });
        commands.register(commands.metaBuilder("fclretry").plugin(this).build(),(SimpleCommand)i -> {
            if (i.source() instanceof Player p && waiting.containsKey(p)) retry(p);
        });
    }
    private synchronized void manage(String action) {
        if (action.equals("status")) {
            var versions=new TreeMap<Integer,Integer>();
            proxy.getAllPlayers().forEach(p->versions.merge(protocol.read(p),1,Integer::sum));
            log.info("NETWORK nodes={} waiting={} pending={} protocols={}",config.nodes().size(),waiting.size(),pending.size(),versions);
            for (var node:config.nodes().values()) {
                var e=node.view(now());
                log.info("NODE {} {} {} {}/{} {}",e.id(),e.access(),e.bridge(),e.online(),e.max(),
                        e.metrics()==null?"-":e.metrics().platform());
            }
            return;
        }
        if (!Set.of("check","reload").contains(action)) { log.info("fclnet status|check|reload"); return; }
        try {
            var next=Catalog.load(proxy,path);
            if (config.port()!=next.port() || !config.lobby().equals(next.lobby()) || !config.waiting().equals(next.waiting())) {
                log.warn("NETWORK restart required"); return;
            }
            if (action.equals("reload")) {
                gateway.reconfigure(next);
                config=next;
            }
            log.info("NETWORK {} OK nodes={}",action,next.nodes().size());
        } catch (Exception invalid) {
            // Parser exceptions can include complete configuration lines.
            log.warn("NETWORK {} rejected ({})",action,invalid.getClass().getSimpleName());
        }
    }
    @Subscribe public synchronized void stop(ProxyShutdownEvent event) throws InterruptedException {
        stopping=true;
        if (gateway!=null) gateway.stop(1500);
    }
    private synchronized void retryBind() {
        if (stopping || !gateway.retryDue(System.nanoTime())) return;
        // Java-WebSocket shuts down its selector on bind failure. It cannot be restarted.
        log.warn("CONTROL retrying 127.0.0.1:{}",config.port());
        gateway=new Gateway(config,proxy,log);
        gateway.start();
    }
    private static String name(RegisteredServer s) { return s.getServerInfo().getName(); }
    private static long now() { return System.currentTimeMillis(); }
    private void probe() {
        for (var node:config.nodes().values()) {
            var server=proxy.getServer(node.config.id()).orElse(null);
            if (server==null) { update(node,null); continue; }
            long start=System.nanoTime();
            server.ping().orTimeout(3,TimeUnit.SECONDS).whenComplete((reply,error) -> {
                if (error!=null) { update(node,null); return; }
                var players=reply.getPlayers().orElse(null);
                var motd=PlainTextComponentSerializer.plainText().serialize(reply.getDescriptionComponent());
                var version=reply.getVersion().getName();
                update(node,new Node.Ping(players==null?-1:players.getOnline(),players==null?-1:players.getMax(),
                    version.substring(0,Math.min(48,version.length())),motd.substring(0,Math.min(80,motd.length())),
                    (System.nanoTime()-start)/1_000_000));
            });
        }
    }
    private void update(Node node,Node.Ping ping) {
        if (config.nodes().get(node.config.id())!=node) return;
        var old=node.view(now());
        node.ping(ping,now());
        var state=node.view(now());
        if (old.reach()!=state.reach() || old.access()!=state.access())
            log.info("PING {} {} {}",node.config.id(),state.reach(),state.access());
        if (old.reach()!=Reach.OFFLINE && state.reach()==Reach.OFFLINE)
            proxy.getAllPlayers().stream().filter(p -> p.hasPermission("fcl.alerts"))
                .forEach(p -> p.sendMessage(Component.text(node.config.name()+" 连续探测失败")));
    }
    private Routing.Choice check(Player player,Node node) {
        var id=node.config.id();
        var server=proxy.getServer(id).orElse(null);
        if (server==null) return new Routing.Choice(node,Access.OFFLINE,0,null);
        int reserved=0;
        for (var item:pending.entrySet())
            if (item.getKey()!=player && item.getValue().destination().equals(id)) reserved++;
        return Routing.check(node,now(),server.getPlayersConnected().size(),reserved,
                protocol.read(player),player::hasPermission);
    }
    private Access access(Player player,String id) {
        Node node=config.nodes().get(id);
        return node==null?Access.DENIED:check(player,node).access();
    }
    private static boolean matches(Node node,Request request) {
        return node.role.equals("bridge") && node.config.visible() &&
                request.target().equals(request.group()?node.config.group():node.config.id());
    }
    @Subscribe public synchronized void before(ServerPreConnectEvent e) {
        var target=e.getResult().getServer().orElse(null);
        if (target==null) return;
        var p=e.getPlayer();
        String id=name(target);
        var request=pending.get(p);
        if (config==null || access(p,id)!=Access.READY ||
                config.nodes().get(id).role.equals("bridge") && (request==null || !request.destination().equals(id) || !matches(config.nodes().get(id),request.request())) ||
                config.waiting().contains(id) && !attempts(p).contains(id))
            e.setResult(ServerPreConnectEvent.ServerResult.denied());
    }
    static String normalizeChat(String input) {
        return java.text.Normalizer.normalize(input,java.text.Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).replaceAll("[\\p{Z}\\p{C}\\s]+","");
    }
    private void relay(Player player,String server,String text) {
        if (!config.chatServers().contains(server) || !player.hasPermission("fcl.chat.global") || !social.sends(player)) {
            player.sendMessage(Component.text("全局频道未开放或无权使用。"));return;
        }
        if (!accept(player,text)) return;
        gateway.chat(new Relay(player.getUniqueId(),player.getUsername(),server,text,Set.of()),p->social.receives(p,player.getUniqueId()));
        var message=Component.text("[全局/"+server+"] "+player.getUsername()+" › "+text);
        for (String id:config.chatServers()) if (config.nodes().get(id).role.equals("bridge"))
            proxy.getServer(id).ifPresent(s->s.getPlayersConnected().stream()
                    .filter(p->p.hasPermission("fcl.chat.global") && social.receives(p,player.getUniqueId())).forEach(p->p.sendMessage(message)));
    }
    private boolean accept(Player player,String text) {
        String key=normalizeChat(text);
        if (key.isEmpty() || text.codePointCount(0,text.length())>256 || text.codePoints().anyMatch(Character::isISOControl)
                || config.chatFilter().stream().anyMatch(key::contains)) {
            player.sendMessage(Component.text("跨服频道拒绝了该内容。"));return false;
        }
        synchronized(chatCooldown) {
            var previous=chatCooldown.get(player);
            if (previous!=null && now()-previous.time()<(previous.text().equals(key)?10000:1500)) {
                player.sendMessage(Component.text("跨服频道发送过快。"));return false;
            }
            chatCooldown.put(player,new Recent(now(),key));
        }
        return true;
    }
    private void chat(PluginMessageEvent event) {
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (!(event.getSource() instanceof ServerConnection sc) || !(event.getTarget() instanceof Player p)
                || sc.getPlayer()!=p || p.getCurrentServer().orElse(null)!=sc || event.getData().length>4096) return;
        String id=name(sc.getServer());
        var node=config.nodes().get(id);
        if (node==null || !node.role.equals("lobby")) return;
        ChatRequest req;
        try { req=decode(new String(event.getData(),java.nio.charset.StandardCharsets.UTF_8),ChatRequest.class); }
        catch (RuntimeException ex) { return; }
        long time=now();
        if (req.text()==null || req.request()==null || !p.getUniqueId().equals(req.player()) || !fresh(req.time(),time,5000)
                || !gateway.valid(id,req.generation()) || seen.size()>=4096 || seen.putIfAbsent(req.request(),time)!=null) return;
        relay(p,id,req.text());
    }
    @Subscribe public void message(PluginMessageEvent event) {
        if (CHAT_ID.equals(event.getIdentifier())) { chat(event);return; }
        if (SOCIAL_ID.equals(event.getIdentifier())) { social.sync(event); return; }
        boolean group=GROUP_ID.equals(event.getIdentifier());
        if (!group && !CHANNEL_ID.equals(event.getIdentifier())) return;
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (config==null || !(event.getSource() instanceof ServerConnection sc) ||
                !(event.getTarget() instanceof Player p) || sc.getPlayer()!=p ||
                p.getCurrentServer().orElse(null)!=sc || !name(sc.getServer()).equals(config.lobby())) return;
        Request req;
        try { req=request(event.getData()); } catch (RuntimeException invalid) { return; }
        long time=now();
        if (!p.getUniqueId().equals(req.player()) || !fresh(req.time(),time,5000)
                || !gateway.valid(config.lobby(),req.generation()) || seen.size()>=4096 ||
                seen.putIfAbsent(req.request(),time)!=null) return;
        if (req.group()!=group) return;
        Attempt attempt;
        RegisteredServer target;
        synchronized(this) {
            if (p.getCurrentServer().orElse(null)!=sc || !gateway.valid(config.lobby(),req.generation())) return;
            if (time-cooldown.getOrDefault(p,0L)<2000 || pending.containsKey(p)) {
                result(req,Access.BUSY,null); return;
            }
            var candidates=config.nodes().values().stream().filter(n->matches(n,req)).map(n->check(p,n)).toList();
            var mode=config.routing().getOrDefault(req.target(),Routing.Mode.LEAST);
            var choice=Routing.choose(candidates,mode).orElse(null);
            if (choice==null || choice.access()!=Access.READY) {
                result(req,choice==null?Access.DENIED:choice.access(),null); return;
            }
            String id=choice.node().config.id();
            target=proxy.getServer(id).orElse(null);
            if (target==null) { result(req,Access.OFFLINE,null); return; }
            attempt=new Attempt(req,id);
            pending.put(p,attempt);
            cooldown.put(p,time);
        }
        try {
            p.createConnectionRequest(target).connect().orTimeout(10,TimeUnit.SECONDS).whenComplete((out,error) -> {
                if (!pending.remove(p,attempt)) return;
                boolean arrived=p.getCurrentServer().map(s -> s.getServer().equals(target)).orElse(false);
                result(req,arrived?Access.SUCCESS:error instanceof TimeoutException?Access.TIMEOUT:Access.FAILED,attempt.destination());
            });
        } catch (RuntimeException error) {
            if (pending.remove(p,attempt)) result(req,Access.FAILED,attempt.destination());
        }
    }
    private void result(Request req,Access status,String destination) {
        log.info("TRANSFER {} {} {}",req.request(),destination==null?req.target():destination,status);
        gateway.result(config.lobby(),new Result(req.request(),req.player(),req.target(),status,destination));
    }

    private Set<String> attempts(Player p) { return tried.computeIfAbsent(p,k -> ConcurrentHashMap.newKeySet()); }
    private RegisteredServer fallback(Player p) {
        var visited=attempts(p);
        var chain=new ArrayList<String>();
        chain.add(config.lobby());
        chain.addAll(config.waiting());
        for (String id:chain) if (access(p,id)==Access.READY && visited.add(id)) return proxy.getServer(id).orElse(null);
        return null;
    }
    private static Component unavailable() { return Component.text("大厅暂不可用，暂无其他等待节点，请稍后重试。"); }
    @Subscribe public void initial(PlayerChooseInitialServerEvent e) {
        var target=config==null?null:fallback(e.getPlayer());
        if (target==null) e.getPlayer().disconnect(unavailable());
        else e.setInitialServer(target);
    }
    @Subscribe public void kick(KickedFromServerEvent e) {
        if (config==null) return;
        Player p=e.getPlayer();
        if (e.kickedDuringServerConnect() && p.getCurrentServer().isPresent()) {
            e.setResult(KickedFromServerEvent.Notify.create(Component.text("目标拒绝连接，请稍后重试。")));
            return;
        }
        attempts(p).add(name(e.getServer()));
        RegisteredServer target=fallback(p);
        if (target!=null) e.setResult(KickedFromServerEvent.RedirectPlayer.create(target));
        else e.setResult(KickedFromServerEvent.DisconnectPlayer.create(unavailable()));
    }
    @Subscribe public void connected(ServerConnectedEvent e) {
        Player p=e.getPlayer();
        clearWait(p);
        if (config==null) return;
        if (config.waiting().contains(name(e.getServer()))) {
            Component notice=Component.text("正在等待大厅恢复 · /fclretry 手动重试");
            BossBar bar=BossBar.bossBar(notice,1,BossBar.Color.YELLOW,BossBar.Overlay.PROGRESS);
            waiting.put(p,new Wait(now(),bar));
            p.showTitle(Title.title(Component.text("大厅暂不可用"),notice));
            p.showBossBar(bar);
            p.sendMessage(notice);
            log.info("WAIT entered {}",name(e.getServer()));
        } else tried.remove(p);
    }
    private void clearWait(Player p) {
        var w=waiting.remove(p);
        if (w!=null) p.hideBossBar(w.bar());
    }
    @Subscribe public void disconnect(DisconnectEvent e) {
        var p=e.getPlayer();
        clearWait(p);
        tried.remove(p);
        moving.remove(p);
        cooldown.remove(p);
        synchronized(chatCooldown) { chatCooldown.remove(p); }
        pending.remove(p);
        social.leave(p);
    }
    private void retry(Player p) {
        if (access(p,config.lobby())==Access.READY && now()-cooldown.getOrDefault(p,0L)>=2000)
            move(p,proxy.getServer(config.lobby()).orElseThrow());
    }
    private void move(Player p,RegisteredServer server) {
        if (!waiting.containsKey(p) || !moving.add(p)) return;
        cooldown.put(p,now());
        p.createConnectionRequest(server).connect().orTimeout(10,TimeUnit.SECONDS)
                .whenComplete((result,error) -> moving.remove(p));
    }
    private void tick() {
        if (gateway.retryDue(System.nanoTime())) retryBind();
        gateway.sweep();
        long time=now();
        seen.values().removeIf(when -> time-when>10000);
        int batch=config.recoveryBatch();
        var queue=new ArrayList<>(waiting.entrySet());
        queue.sort(Comparator.comparingLong(item->cooldown.getOrDefault(item.getKey(),item.getValue().start())));
        for (var item:queue) {
            Player player=item.getKey();
            Wait wait=item.getValue();
            float remaining=1-(time-wait.start())/(config.timeout()*1000f);
            wait.bar().progress(Math.clamp(remaining,0f,1f));
            if (moving.contains(player) || time-cooldown.getOrDefault(player,0L)<2000) continue;
            if (remaining<=0) {
                RegisteredServer next=fallback(player);
                if (next==null) player.disconnect(unavailable());
                else move(player,next);
            } else if (batch>0 && access(player,config.lobby())==Access.READY) { batch--; retry(player); }
        }
    }
}
