package cn.fancraft.protocol;

import com.google.gson.Gson;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.java_websocket.drafts.Draft_6455;

/** v1 always sends a complete directory. Null means unavailable, including metrics. */
public final class Wire {
    private Wire() {}
    public static final String CHANNEL="fancraft:bridge";
    public static final int LIMIT=65536, TTL=15000;
    private static final Gson JSON=new Gson();
    public static Draft_6455 draft() { return new Draft_6455(List.of(),LIMIT); }
    public static String id(String s) {
        if (s==null || !s.matches("[a-z][a-z0-9_-]{0,31}")) throw new IllegalArgumentException("无效节点 ID");
        return s;
    }
    public enum Reach { UNKNOWN, ONLINE, OFFLINE }
    public enum Link { DISABLED, MISSING, AUTHENTICATED, EXPIRED, INCOMPATIBLE }
    public enum Access {
        READY("可进入"), FULL("已满员"), MAINTENANCE("维护中"), WHITELIST("白名单"),
        DENIED("无权限"), VERSION("当前客户端版本不适用"), PENDING("状态未知"), OFFLINE("离线"), REQUIRED("缺少 Bridge"),
        BUSY("正在转服，请稍后"), FAILED("连接失败"), TIMEOUT("请求超时"), SUCCESS("连接成功");
        public final String text;
        Access(String text) { this.text=text; }
    }
    public record Sample(Double tps,Double mspt,long heapMiB,long uptimeSeconds,boolean whitelist,
                         String platform,Integer players,Integer capacity,Long heapLimitMiB) {
        public Sample(Double tps,Double mspt,long heapMiB,long uptimeSeconds,boolean whitelist) {
            this(tps,mspt,heapMiB,uptimeSeconds,whitelist,null,null,null,null);
        }
        public Sample {
            if (tps!=null && (!Double.isFinite(tps)||tps<0||tps>21)
                    || mspt!=null && (!Double.isFinite(mspt)||mspt<0) || heapMiB<0 || uptimeSeconds<0
                    || platform!=null && !Set.of("paper","fabric").contains(platform)
                    || players!=null && players<0 || capacity!=null && capacity<0 || heapLimitMiB!=null && heapLimitMiB<1)
                throw new IllegalArgumentException();
        }
    }
    public record Beat(long seq,long time,boolean maintenance,Sample metrics) {}
    public record Entry(String id,String name,String group,String icon,String description,Reach reach,Link bridge,
                        Access access,Integer online,Integer max,String version,String motd,Long latency,
                        long pingAt,long measuredAt,Sample metrics) {
        public Integer slots() { return online==null || max==null?null:Math.max(0,max-online); }
    }
    public record Directory(UUID generation,int online,List<Entry> servers,Map<UUID,Set<String>> roles) {
        public Directory(UUID generation,int online,List<Entry> servers) { this(generation,online,servers,Map.of()); }
        public Directory {
            servers=List.copyOf(servers);
            Objects.requireNonNull(generation);
            var copy=new HashMap<UUID,Set<String>>();
            if (roles!=null) {
                if (roles.size()>50) throw new IllegalArgumentException("权限快照超限");
                roles.forEach((id,names)->{
                    if (names.size()>8 || names.stream().anyMatch(s->!s.matches("[a-z][a-z0-9_-]{0,23}")))
                        throw new IllegalArgumentException("权限组无效");
                    copy.put(id,Set.copyOf(names));
                });
            }
            roles=Map.copyOf(copy);
        }
    }
    public record Request(UUID generation,UUID request,UUID player,String target,long time,boolean group) {
        public Request(UUID generation,UUID request,UUID player,String target,long time) {
            this(generation,request,player,target,time,false);
        }
        public Request {
            Objects.requireNonNull(generation);
            Objects.requireNonNull(request);
            Objects.requireNonNull(player);
            id(target);
        }
    }
    public record Result(UUID request,UUID player,String target,Access access,String destination) {
        public Result(UUID request,UUID player,String target,Access access) { this(request,player,target,access,null); }
        public Result {
            if (destination!=null) id(destination);
        }
    }
    public static final String SOCIAL_CHANNEL="fancraft:social";
    public record Privacy(UUID generation,UUID player,long time,boolean direct,boolean global,boolean notices,
                          boolean muted,boolean hidden,Set<UUID> ignored) {
        public Privacy {
            ignored=Set.copyOf(ignored);
            if (ignored.size()>32) throw new IllegalArgumentException("屏蔽名单超限");
        }
    }
    public static final String CHAT_CHANNEL="fancraft:chat";
    public record ChatRequest(UUID generation,UUID request,UUID player,long time,String text) {}
    public record Relay(UUID sender,String name,String server,String text,Set<UUID> viewers) {
        public Relay { viewers=Set.copyOf(viewers); }
    }
    public record Update(long seq,long time,Directory directory,Result result,Relay chat) {
        public Update(long seq,long time,Directory directory,Result result) { this(seq,time,directory,result,null); }
    }
    public static boolean fresh(long sent,long now,long age) { return sent>=now-age && sent<=now+2000; }
    public static String encode(Object message) {
        String json=JSON.toJson(message);
        if (json.getBytes(StandardCharsets.UTF_8).length>LIMIT) throw new IllegalArgumentException("消息过长");
        return json;
    }
    public static <T> T decode(String json,Class<T> type) {
        if (json.length()>LIMIT) throw new IllegalArgumentException();
        return Objects.requireNonNull(JSON.fromJson(json,type));
    }
    public static Request request(byte[] bytes) {
        if (bytes.length>512) throw new IllegalArgumentException();
        return decode(new String(bytes,StandardCharsets.UTF_8),Request.class);
    }
}
