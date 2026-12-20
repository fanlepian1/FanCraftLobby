package cn.fancraft.gsit;

import cn.fancraft.lobby.api.FCLExtension;
import net.minestom.server.coordinate.*;
import net.minestom.server.entity.*;
import net.minestom.server.entity.metadata.other.ArmorStandMeta;
import java.util.*;

/** Only seats and edges that this extension owns can be removed. */
public final class GSit implements FCLExtension {
    private record Seat(Pos pos,BlockVec block) {}
    private record Pose(String name,Entity mount,BlockVec block) {}
    private record Request(Player requester,long expires) {}
    private final Map<Player,Pose> active=new HashMap<>();
    private final Map<Player,Request> requests=new HashMap<>();
    private final Map<Player,Long> cooldown=new HashMap<>();
    private final Map<BlockVec,Seat> seats=new HashMap<>();
    private final Set<BlockVec> occupied=new HashSet<>();
    private Context context;
    private Set<String> enabled;
    private int layers,delay,timeout;
    private boolean permissions,emptyHand;
    private String policy;
    private long changes;

    @Override public void enable(Context ctx) {
        context=ctx;
        var cfg=ctx.config();
        var modes=new HashSet<String>();
        for (String option:List.of("sit","lay","crawl","spin","stairs","slabs","ride"))
            if (Boolean.TRUE.equals(cfg.get(option))) modes.add(option);
        enabled=Set.copyOf(modes);
        layers=(int)cfg.get("max-layers");
        delay=(int)cfg.get("cooldown-ms");
        timeout=(int)cfg.getOrDefault("request-seconds",15);
        if (timeout<3 || timeout>60) throw new IllegalArgumentException("request-seconds 范围 3～60");
        permissions=(boolean)cfg.getOrDefault("require-permission",false);
        emptyHand=(boolean)cfg.getOrDefault("empty-hand",false);
        policy=(String)cfg.get("policy");
        if (layers<2 || layers>8 || delay<0 || delay>30000 ||
                !Set.of("direct","consent","allow","deny").contains(policy)) throw new IllegalArgumentException();
        for (Object obj:(List<?>)cfg.getOrDefault("chairs",List.of())) {
            if (!(obj instanceof List<?> list) || list.size()!=5) throw new IllegalArgumentException();
            double[] n=list.stream().mapToDouble(x->((Number)x).doubleValue()).toArray();
            if (!Arrays.stream(n).allMatch(Double::isFinite) || Math.abs(n[3])>1) throw new IllegalArgumentException();
            var key=new BlockVec(n[0],n[1],n[2]);
            var seat=new Seat(new Pos(n[0],n[1]+n[3],n[2],(float)n[4],0),key);
            if (seats.put(key,seat)!=null) throw new IllegalArgumentException();
        }
        for (String cmd:List.of("sit","lay","crawl","spin")) if (enabled.contains(cmd))
            ctx.command(cmd,null,(p,arg)->toggle(p,cmd,null));
        if (enabled.contains("ride")) ctx.command("ride",null,this::command);
    }
    private boolean ready(Player p) {
        long now=System.nanoTime();
        if (now<cooldown.getOrDefault(p,Long.MIN_VALUE)) return false;
        cooldown.put(p,now+delay*1_000_000L);
        return true;
    }
    @Override public void block(Player p,BlockVec pos) {
        if (!enabled.contains("sit") || emptyHand && !p.getItemInMainHand().isAir() || p.isSneaking() || !p.getInstance().isChunkLoaded(pos)) return;
        Seat seat=seats.get(pos);
        if (seat==null) {
            var block=p.getInstance().getBlock(pos);
            String type=block.key().value();
            if (!(enabled.contains("stairs") && type.endsWith("_stairs") ||
                    enabled.contains("slabs") && type.endsWith("_slab"))) return;
            double height="top".equals(block.getProperty("half")) || "top".equals(block.getProperty("type"))
                    || "double".equals(block.getProperty("type"))?1:.5;
            seat=new Seat(new Pos(pos.x()+.5,pos.y()+height,pos.z()+.5,p.getPosition().yaw(),0),pos);
        }
        if (!p.getInstance().getBlock(pos.add(0,1,0)).isAir()) return;
        toggle(p,"sit",seat);
    }
    private boolean permitted(Player p,String mode) {
        return context.interaction(p,"pose") && (!permissions || context.allowed(p,"fcl.gsit."+mode));
    }
    private void toggle(Player p,String name,Seat seat) {
        Pose existing=active.get(p);
        if (existing!=null && existing.name().equals(name)) { reset(p); return; }
        if (!permitted(p,name)) { p.sendMessage("当前无法使用这个姿态。"); return; }
        if (!ready(p) || p.isFlying() || p.getOpenInventory()!=null) return;
        var at=p.getPosition();
        BlockVec key=seat==null?new BlockVec(at.x(),at.y(),at.z()):seat.block();
        if (name.equals("sit") && occupied.contains(key)) { p.sendMessage("这里已经有人坐了。"); return; }
        reset(p);
        if (p.getVehicle()!=null) return;
        var meta=p.getPlayerMeta();
        switch (name) {
            case "sit" -> {
                var stand=new Entity(EntityType.ARMOR_STAND);
                stand.setInvisible(true);
                stand.setNoGravity(true);
                var marker=(ArmorStandMeta)stand.getEntityMeta();
                marker.setMarker(true);
                marker.setSmall(true);
                Pos pos=seat==null?p.getPosition():seat.pos();
                // Player.setView emits EntityTeleportEvent. Apply facing before claiming this seat.
                if (seat!=null) p.setView(pos.yaw(),0);
                stand.setInstance(p.getInstance(),pos).join();
                active.put(p,new Pose(name,stand,key));
                occupied.add(key);
                stand.addPassenger(p);
                changes++;
                return;
            }
            case "lay" -> { meta.setBedInWhichSleepingPosition(key); p.setPose(EntityPose.SLEEPING); }
            case "crawl" -> { meta.setSwimming(true); p.setPose(EntityPose.SWIMMING); }
            case "spin" -> { meta.setInRiptideSpinAttack(true); p.setPose(EntityPose.SPIN_ATTACK); }
            default -> throw new IllegalArgumentException();
        }
        changes++;
        active.put(p,new Pose(name,null,null));
    }
    private void command(Player p,String arg) {
        switch (arg) {
            case "on","off" -> {
                boolean on=arg.equals("on");
                context.preference(p,"ride_allowed",on);
                if (!on) reset(p);
                p.sendMessage(on?"已允许骑乘":"已拒绝骑乘");
            }
            case "accept","reject" -> {
                var request=requests.remove(p);
                if (request!=null && request.expires()>System.nanoTime() && arg.equals("accept"))
                    attach(request.requester(),p);
            }
            default -> {
                var other=context.online(arg);
                if (other==null) p.sendMessage("/ride 玩家名 | on | off | accept | reject");
                else target(p,other);
            }
        }
    }
    private boolean allowed(Player p) {
        Object value=context.preference(p,"ride_allowed");
        return value instanceof Boolean flag?flag:!policy.equals("deny");
    }
    private boolean nearby(Player p,Player other) {
        return p!=other && p.isOnline() && other.isOnline() && p.getInstance()==other.getInstance() &&
                permitted(p,"ride") && context.interaction(other,"pose") && context.interaction(p,"players") &&
                context.interaction(other,"players") && p.getPosition().distance(other.getPosition())<=4 && context.visible(p,other) && context.visible(other,p);
    }
    @Override public void target(Player p,Player other) {
        if (!enabled.contains("ride") || !nearby(p,other) || !ready(p)) return;
        if (!allowed(other)) { p.sendMessage("对方未开启骑乘。"); return; }
        if (policy.equals("consent")) {
            var previous=requests.get(other);
            if (previous!=null && previous.expires()>System.nanoTime()) return;
            requests.put(other,new Request(p,System.nanoTime()+timeout*1_000_000_000L));
            other.sendMessage(p.getUsername()+" 想骑乘你，"+timeout+" 秒内使用 /ride accept 或 /ride reject");
        } else attach(p,other);
    }
    private void attach(Player p,Player other) {
        if (!nearby(p,other) || !allowed(other) || other.hasPassenger() || p.hasPassenger()) return;
        int count=1;
        for (Entity node=other;node instanceof Player;node=node.getVehicle())
            if (node==p || ++count>layers) { p.sendMessage("无法循环骑乘或超过层数。"); return; }
        reset(p);
        if (p.getVehicle()!=null) return;
        other.addPassenger(p);
        active.put(p,new Pose("ride",other,null));
        changes++;
    }
    @Override public void shift(Player p) { reset(p); }
    @Override public void leave(Player p) { reset(p); cooldown.remove(p); }
    @Override public void reset(Player p) {
        requests.entrySet().removeIf(e->e.getKey()==p || e.getValue().requester()==p);
        for (var passenger:List.copyOf(p.getPassengers()))
            if (passenger instanceof Player rider && active.containsKey(rider) && active.get(rider).mount()==p) reset(rider);
        var pose=active.remove(p);
        if (pose==null) return;
        if (pose.mount()!=null && p.getVehicle()==pose.mount()) pose.mount().removePassenger(p);
        if (pose.block()!=null) {
            occupied.remove(pose.block());
            if (!pose.mount().isRemoved()) pose.mount().remove();
        }
        var meta=p.getPlayerMeta();
        switch (pose.name()) {
            case "lay" -> meta.setBedInWhichSleepingPosition(null);
            case "crawl" -> meta.setSwimming(false);
            case "spin" -> meta.setInRiptideSpinAttack(false);
            default -> { return; }
        }
        p.setPose(EntityPose.STANDING);
    }
    @Override public void tick() {
        requests.values().removeIf(r->r.expires()<System.nanoTime());
        for (Player p:List.copyOf(active.keySet())) {
            var pose=active.get(p);
            if (pose!=null && (!p.isOnline() || !permitted(p,pose.name()) || p.isFlying() || pose.mount()!=null && p.getVehicle()!=pose.mount() ||
                    pose.mount() instanceof Player other && !nearby(p,other))) reset(p);
        }
    }
    @Override public String diagnostics() {
        return "poses="+active.size()+" chairs="+occupied.size()+" poseChanges="+changes+" rideRequests="+requests.size();
    }
    @Override public void close() {
        List.copyOf(active.keySet()).forEach(this::reset);
        requests.clear();
        cooldown.clear();
    }
}
