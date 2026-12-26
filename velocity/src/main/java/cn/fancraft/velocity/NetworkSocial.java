package cn.fancraft.velocity;

import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.proxy.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.*;
import net.kyori.adventure.text.Component;
import static cn.fancraft.protocol.Wire.*;

final class NetworkSocial {
    private record Snapshot(ServerConnection source,Privacy flags) {}
    private static final class Session {
        volatile Snapshot snapshot;
        volatile UUID reply;
        volatile boolean direct=true;
        final Map<UUID,String> blocked=new ConcurrentHashMap<>();
    }
    private final Map<Player,Session> sessions=new ConcurrentHashMap<>();
    private final ProxyServer proxy;
    private final Supplier<Gateway> gateway;
    private final Supplier<Catalog> config;
    private final BiPredicate<Player,String> accept;

    NetworkSocial(ProxyServer proxy,Supplier<Gateway> gateway,Supplier<Catalog> config,BiPredicate<Player,String> accept) {
        this.proxy=proxy;
        this.gateway=gateway;
        this.config=config;
        this.accept=accept;
    }
    void leave(Player p) {
        sessions.remove(p);
        for (var s:sessions.values()) if (p.getUniqueId().equals(s.reply)) s.reply=null;
    }
    void sync(PluginMessageEvent event) {
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (!(event.getSource() instanceof ServerConnection sc) || !(event.getTarget() instanceof Player p)
                || sc.getPlayer()!=p || p.getCurrentServer().orElse(null)!=sc || event.getData().length>4096) return;
        String id=sc.getServerInfo().getName();
        var node=config.get().nodes().get(id);
        if (node==null || !node.role.equals("lobby")) return;
        Privacy next;
        try { next=decode(new String(event.getData(),StandardCharsets.UTF_8),Privacy.class); }
        catch (RuntimeException invalid) { return; }
        if (!p.getUniqueId().equals(next.player()) || !fresh(next.time(),System.currentTimeMillis(),5000)
                || !gateway.get().valid(id,next.generation())) return;
        var state=sessions.computeIfAbsent(p,k->new Session());
        synchronized(state) {
            if (p.getCurrentServer().orElse(null)!=sc) return;
            var old=state.snapshot;
            if (old==null || old.source()!=sc || old.flags().time()<next.time()) state.snapshot=new Snapshot(sc,next);
        }
    }
    // On the next lobby connection require a fresh, authenticated snapshot before delivery.
    private Privacy flags(Player p) {
        if (p==null || !p.isActive()) return null;
        var sc=p.getCurrentServer().orElse(null);
        if (sc==null) return null;
        var cfg=config.get();
        String id=sc.getServerInfo().getName();
        var session=sessions.get(p);
        if (!cfg.chatServers().contains(id) || session==null) return null;
        var s=session.snapshot;
        if (s==null) return null;
        if (cfg.nodes().get(id).role.equals("lobby") && (sc!=s.source() ||
                !fresh(s.flags().time(),System.currentTimeMillis(),TTL) || !gateway.get().valid(id,s.flags().generation()))) return null;
        return s.flags();
    }
    private boolean ignores(Player p,Privacy flags,UUID other) {
        var state=sessions.get(p);
        return state==null || state.blocked.containsKey(other) || flags.ignored().contains(other);
    }
    boolean receives(Player p,UUID sender) {
        var f=flags(p);
        return f!=null && f.global() && !ignores(p,f,sender);
    }
    boolean sends(Player p) {
        var f=flags(p);
        return f!=null && f.global() && !f.muted() && !f.hidden();
    }
    private static void tell(Player p,String text) { p.sendMessage(Component.text(text)); }
    private static void unavailable(Player p) { tell(p,"对方无法接收消息。"); }
    void execute(String cmd,Player p,String[] args) {
        var self=flags(p);
        var session=sessions.get(p);
        if (self==null || session==null) { tell(p,"跨服消息暂不可用。");return; }
        if (cmd.equals("fclprivacy")) {
            if (args.length==1 && Set.of("on","off").contains(args[0])) session.direct=args[0].equals("on");
            tell(p,"本次连接跨服私聊 "+(session.direct?"开启":"关闭")+" · /fclprivacy on|off");
            return;
        }
        if (cmd.equals("fclignore") || cmd.equals("fclunignore")) {
            if (args.length!=1) { tell(p,"本次连接已屏蔽 "+session.blocked.values());return; }
            if (cmd.equals("fclunignore")) {
                session.blocked.values().removeIf(n->n.equalsIgnoreCase(args[0]));
                tell(p,"已移除会话屏蔽。");return;
            }
            var target=proxy.getPlayer(args[0]).orElse(null);
            var other=flags(target);
            if (target==p || other==null || other.hidden()) { unavailable(p);return; }
            synchronized(session.blocked) {
                if (session.blocked.size()>=32) { tell(p,"屏蔽列表已满。");return; }
                session.blocked.put(target.getUniqueId(),target.getUsername());
            }
            tell(p,"已添加会话屏蔽。");return;
        }
        boolean notice=cmd.equals("fclnotice");
        if (self.muted() || self.hidden() || !p.hasPermission(notice?"fcl.chat.announce":"fcl.chat.private")) {
            tell(p,"无权发送。");return;
        }
        int offset=cmd.equals("fclmsg")?1:0;
        if (args.length<=offset) { tell(p,"/"+cmd+(offset==1?" 玩家":"")+" 内容");return; }
        String text=String.join(" ",Arrays.copyOfRange(args,offset,args.length));
        if (notice) {
            if (!accept.test(p,text)) return;
            var message=Component.text("[全服公告] "+text);
            for (var viewer:proxy.getAllPlayers()) {
                var f=flags(viewer);
                if (f!=null && f.notices() && viewer.hasPermission("fcl.chat.global")
                        && !ignores(viewer,f,p.getUniqueId())) viewer.sendMessage(message);
            }
            return;
        }
        UUID reply=session.reply;
        var target=offset==1?proxy.getPlayer(args[0]).orElse(null):reply==null?null:proxy.getPlayer(reply).orElse(null);
        var other=flags(target);
        if (other==null || target==p || other.hidden() || !self.direct() || !other.direct() ||
                !target.hasPermission("fcl.chat.private") || !session.direct ||
                ignores(p,self,target.getUniqueId()) || ignores(target,other,p.getUniqueId())) { unavailable(p);return; }
        var recipient=sessions.get(target);
        if (recipient==null || !recipient.direct) { unavailable(p);return; }
        if (!accept.test(p,text)) return;
        recipient.reply=p.getUniqueId();
        session.reply=target.getUniqueId();
        tell(target,"[跨服私聊] "+p.getUsername()+" → 你 · "+text);
        tell(p,"[跨服私聊] 你 → "+target.getUsername()+" · "+text);
    }
}
