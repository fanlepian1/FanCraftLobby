package cn.fancraft.lobby.bootstrap;

import static cn.fancraft.protocol.Wire.*;
import cn.fancraft.protocol.Control;
import cn.fancraft.lobby.services.SqliteStore;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.BooleanSupplier;
import net.kyori.adventure.text.Component;
import net.minestom.server.entity.Player;

/** Socket callbacks only publish immutable data. Game operations run under Gameplay's lock. */
final class Network implements AutoCloseable {
    private record Pending(Player player,Request request) {}
    private final SqliteStore store;
    private final Map<UUID,Pending> pending=new HashMap<>();
    private final ArrayBlockingQueue<Result> results=new ArrayBlockingQueue<>(256);
    private final ArrayBlockingQueue<Update> chat=new ArrayBlockingQueue<>(128);
    private volatile Update snapshot;
    UUID generation() {
        var state=current();
        return state==null?null:state.directory().generation();
    }
    boolean global(Player player,String text) {
        var state=current();
        if (state==null) return false;
        player.sendPluginMessage(CHAT_CHANNEL,encode(new ChatRequest(state.directory().generation(),
                UUID.randomUUID(),player.getUuid(),System.currentTimeMillis(),text)));
        return true;
    }
    Relay pollChat() {
        for (Update item;(item=chat.poll())!=null;)
            if (current()!=null && fresh(item.time(),System.currentTimeMillis(),5000)) return item.chat();
        return null;
    }
    private Update rendered;
    private Control control;
    Network(SqliteStore store) { this.store=store; }
    void start(BooleanSupplier maintenance) {
        control=new Control("lobby",() -> null,maintenance,update -> {
            if (update.directory()!=null) snapshot=update;
            if (update.result()!=null) results.offer(update.result());
            if (update.chat()!=null) chat.offer(update);
        },() -> { snapshot=null;chat.clear(); });
        control.start();
    }
    private Update current() {
        var data=snapshot;
        return data!=null && fresh(data.time(),System.currentTimeMillis(),TTL)?data:null;
    }
    Set<String> groups(UUID player) {
        var data=current();
        return data==null?Set.of():data.directory().roles().getOrDefault(player,Set.of());
    }
    boolean tick() {
        for (Result r;(r=results.poll())!=null;) {
            Pending active=pending.get(r.player());
            if (active==null || !active.request().request().equals(r.request()) ||
                    !active.request().target().equals(r.target())) continue;
            pending.remove(r.player());
            if (r.access()==Access.SUCCESS) {
                if (active.request().group() && r.destination()==null) continue;
                store.lastServer(r.player(),r.destination()==null?r.target():r.destination()).whenComplete((ignored,error) -> {
                    if (error!=null) Lobby.CONTROL.error("保存上次子服失败",error);
                });
            } else if (active.player().isOnline()) notify(active.player(),r.access().text);
        }
        pending.values().removeIf(active -> {
            if (System.currentTimeMillis()-active.request().time()<13000) return false;
            if (active.player().isOnline()) notify(active.player(),Access.TIMEOUT.text);
            return true;
        });
        var next=current();
        if (rendered==next) return false;
        rendered=next;
        return true;
    }
    private static void notify(Player p,String text) { p.sendMessage(Component.text(text)); }
    private static Entry find(Directory data,String id) {
        for (Entry e:data.servers()) if (e.id().equals(id)) return e;
        return null;
    }
    boolean group(Player player,String group) {
        var update=current();
        if (update==null || update.directory().servers().stream().noneMatch(e->e.group().equals(group))) {
            notify(player,"当前服务器组没有可用节点。"); return false;
        }
        return request(player,update,group,group,true);
    }
    boolean connect(Player player,String target) {
        var update=current();
        var entry=update==null?null:find(update.directory(),target);
        if (entry==null) { notify(player,"当前没有可用的目标信息。"); return false; }
        if (entry.access()!=Access.READY && entry.access()!=Access.WHITELIST) { notify(player,entry.access().text); return false; }
        return request(player,update,target,entry.name(),false);
    }
    private boolean request(Player player,Update update,String target,String name,boolean group) {
        var id=player.getUuid();
        if (pending.containsKey(id)) { notify(player,Access.BUSY.text); return false; }
        var req=new Request(update.directory().generation(),UUID.randomUUID(),id,target,System.currentTimeMillis(),group);
        pending.put(id,new Pending(player,req));
        notify(player,"正在连接 "+name+"…");
        player.sendPluginMessage(group?"fancraft:group":CHANNEL,encode(req));
        return true;
    }
    Object read(String key) {
        var update=current();
        if (update==null) return null;
        return value(update.directory(),key);
    }
    static Object value(Directory data,String key) {
        if (key.equals("network_online")) return data.online();
        if (key.equals("network_ready")) return (int)data.servers().stream().filter(s->s.access()==Access.READY).count();
        if (key.startsWith("online:")) {
            var server=find(data,key.substring(7));
            return server==null || server.reach()==Reach.UNKNOWN?null:server.reach()==Reach.ONLINE;
        }
        int pos=key.lastIndexOf('_');
        if (key.startsWith("group_") && pos>6) {
            String group=key.substring(6,pos);
            int total=0;
            boolean found=false;
            for (var server:data.servers()) if (server.group().equals(group)) {
                Integer n=switch(key.substring(pos+1)) {
                    case "online" -> server.online();
                    case "ready" -> server.access()==Access.READY?1:0;
                    case "max" -> server.max();
                    case "slots" -> server.access()==Access.READY?server.slots():Integer.valueOf(0);
                    default -> null;
                };
                if (n==null) return null;
                total+=n;
                found=true;
            }
            return found?total:null;
        }
        if (!key.startsWith("server_") || pos<=7) return null;
        var e=find(data,key.substring(7,pos));
        if (e==null) return null;
        Sample s=e.metrics();
        return switch (key.substring(pos+1)) {
            case "status" -> e.access().text;
            case "access" -> e.access().name();
            case "name" -> e.name();
            case "group" -> e.group();
            case "description" -> e.description();
            case "online" -> e.online();
            case "slots" -> e.slots();
            case "max" -> e.max();
            case "motd" -> e.motd();
            case "version" -> e.version();
            case "latency" -> e.latency();
            case "bridge" -> e.bridge().name();
            case "tps" -> decimal(s==null?null:s.tps());
            case "mspt" -> decimal(s==null?null:s.mspt());
            case "memory" -> s==null?null:s.heapMiB();
            case "platform" -> s==null?null:s.platform();
            case "heaplimit" -> s==null?null:s.heapLimitMiB();
            case "whitelist" -> s==null?null:s.whitelist();
            case "players" -> s==null?null:s.players();
            case "age" -> s==null?null:Math.max(0,System.currentTimeMillis()-e.measuredAt())/1000;
            case "uptime" -> s==null?null:s.uptimeSeconds();
            default -> null;
        };
    }
    private static String decimal(Double number) { return number==null?null:String.format(Locale.ROOT,"%.1f",number); }
    String diagnostics() {
        var data=current();
        if (data==null) return control==null?"network=disabled":"network=stale";
        var out=new StringBuilder("network="+data.directory().online()+" transferring="+pending.size());
        for (var e:data.directory().servers()) out.append(' ').append(e.id()).append('=').append(e.access())
                .append('/').append(e.bridge()).append("/tps=").append(decimal(e.metrics()==null?null:e.metrics().tps()));
        return out.toString();
    }
    @Override public void close() {
        if (control!=null) control.close();
        tick();
        pending.clear();
    }
}
