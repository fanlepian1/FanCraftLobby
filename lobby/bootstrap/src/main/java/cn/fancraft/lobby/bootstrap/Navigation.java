package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.*;
import cn.fancraft.lobby.engine.RegionIndex.Area;
import cn.fancraft.lobby.engine.TravelPlan.*;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.*;
import net.minestom.server.entity.*;
import net.minestom.server.entity.attribute.Attribute;
import net.minestom.server.network.packet.server.play.ParticlePacket;
import net.minestom.server.particle.Particle;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Owned by Gameplay. One pulse for all countdowns, positions and ambient bars. */
final class Navigation {
    private final Gameplay host;
    final LobbyWorld world;
    private final boolean flight;
    volatile TravelPlan plan;
    private long transfers,denied,jumps,visits;
    Navigation(Gameplay host,LobbyWorld world,TravelPlan plan,boolean flight) {
        this.host=host;
        this.world=world;
        this.plan=plan;
        this.flight=flight;
    }
    String diagnostics() {
        return " regions="+plan.regions().areas().size()+" warps="+plan.warps().size()+" regionVisits="+visits+
                " transfers="+transfers+" travelDenied="+denied+" launches="+jumps;
    }
    private static long now() { return System.nanoTime()/1_000_000; }
    private String mapKey() {
        return world.snapshot==null?"generated-"+world.spawn.hashCode():world.snapshot.getFileName().toString();
    }
    final class Session {
        private final Gameplay.User u;
        private final Player p;
        private List<Area> inside=List.of();
        private Pos previous,checked;
        Pos selection;
        private Area pending;
        private boolean confirming,usedJump,loading;
        volatile boolean hidden;
        String warpName="";
        private long due,remind,barAt,lastCheck,previewUntil,nextPreview;
        private long ready=Long.MIN_VALUE,launchReady=Long.MIN_VALUE,portalReady=Long.MIN_VALUE;
        private final Map<String,Long> stayTimes=new HashMap<>();
        private String preview;
        private Bar style;
        private BossBar bar;
        private int frame;
        private long request;
        Session(Gameplay.User user) { u=user;p=u.player; }
        String region() { return inside.isEmpty()?"":inside.getFirst().id(); }
        String names() { return String.join(",",inside.stream().map(Area::id).toList()); }
        private boolean allowed(String permission) { return permission==null || u.allowed(permission); }
        private boolean eligible(Warp warp) { return warp!=null && allowed(warp.permission()) && u.matches(warp.condition()); }
        List<String> warps() {
            return plan.warps().keySet().stream().filter(k->eligible(plan.warps().get(k))).toList();
        }
        boolean flag(String name) {
            boolean result=plan.interactions().getOrDefault(name,true);
            for (var area:inside) if (area.flags().containsKey(name)) {
                result=area.flags().get(name);
                break;
            }
            return result || !name.equals("hide-players") && u.allowed("fcl.interact."+name);
        }
        private List<Area> at(Pos pos) { return plan.regions().at(pos.x(),pos.y(),pos.z()); }
        private boolean permitted(List<Area> areas) {
            for (var a:areas) if (!allowed(a.permission()) && !u.allowed("fcl.region.bypass")) return false;
            return true;
        }
        boolean canLand(Pos point) {
            if (!world.safe(point)) return false;
            var areas=at(point);
            if (!permitted(areas)) return false;
            for (var a:areas) if (a.portal()!=null) return false;
            return true;
        }
        void arrive() {
            reset(false);
            var policy=plan.arrival();
            String key=u.first()?policy.first():policy.returns().get(Objects.toString(u.profile.lastServer(),""));
            var target=key==null?null:plan.warps().get(key);
            if (eligible(target)) {
                destination(LobbyWorld.pos(target.point()),key,true);
                return;
            }
            var random=ThreadLocalRandom.current();
            switch (policy.mode()) {
                case "weighted" -> {
                    int total=0;
                    for (var entry:policy.weights().entrySet()) if (eligible(plan.warps().get(entry.getKey()))) total+=entry.getValue();
                    if (total>0) {
                        int pick=random.nextInt(total);
                        for (var entry:policy.weights().entrySet()) {
                            var warp=plan.warps().get(entry.getKey());
                            if (eligible(warp) && (pick-=entry.getValue())<0) {
                                destination(LobbyWorld.pos(warp.point()),entry.getKey(),true);
                                return;
                            }
                        }
                    }
                }
                case "radius" -> {
                    int r=policy.radius();
                    for (int i=0;i<24;i++) {
                        int x=random.nextInt(-r,r+1),z=random.nextInt(-r,r+1);
                        if (x*x+z*z>r*r) continue;
                        var pos=world.spawn.add(x,0,z);
                        for (int y=3;y>=-3;y--) if (canLand(pos.add(0,y,0))) {
                            destination(pos.add(0,y,0),"",true);
                            return;
                        }
                    }
                }
                case "last" -> {
                    if (u.preference("hub_position") instanceof String data) {
                        var s=data.split(",");
                        if (s.length==6 && s[0].equals(mapKey())) try {
                            Pos saved=new Pos(Double.parseDouble(s[1]),Double.parseDouble(s[2]),Double.parseDouble(s[3]),
                                    Float.parseFloat(s[4]),Float.parseFloat(s[5]));
                            if (Double.isFinite(saved.x()+saved.y()+saved.z()+saved.yaw()+saved.pitch()) && !world.outside(saved)) {
                                destination(saved,"",true);
                                return;
                            }
                        } catch (NumberFormatException ignored) { /* fixed fallback */ }
                    }
                }
                case "random","legacy" -> {
                    if (canLand(p.getPosition())) return;
                }
                default -> { }
            }
            if (p.getPosition().distanceSquared(world.spawn)>0.001) destination(world.spawn,"",true);
        }
        private boolean fail(String line) { denied++;p.sendMessage(line);return false; }
        boolean warp(String id) {
            var warp=plan.warps().get(id);
            if (!eligible(warp)) return fail("传送点不存在或当前不可用。");
            if (loading || now()<ready) return fail("请稍后再传送。");
            ready=now()+warp.cooldown();
            return destination(LobbyWorld.pos(warp.point()),id,false);
        }
        private void back() {
            if (previous==null || !plan.back()) { fail("暂无可返回的位置。");return; }
            if (loading || now()<ready) { fail("请稍后再传送。");return; }
            ready=now()+plan.cooldown();
            destination(previous,"",false);
        }
        private boolean destination(Pos point,String name,boolean arrival) {
            if (world.outside(point)) return fail("目标超出地图边界。");
            if (world.instance.isChunkLoaded(point)) return finish(point,name,arrival);
            loading=true;
            long serial=++request;
            var origin=p.getPosition();
            world.instance.loadChunk(point.chunkX(),point.chunkZ()).whenComplete((chunk,error)->p.scheduleNextTick(ignored->{
                synchronized (host) {
                    if (request!=serial || host.current(p)!=u) return;
                    loading=false;
                    if (error!=null || p.getPosition().distanceSquared(origin)>1 || !name.isEmpty() && !eligible(plan.warps().get(name))) {
                        fail("加载失败、移动或权限变化，传送已取消。");
                        return;
                    }
                    finish(point,name,arrival);
                }
            }));
            return true;
        }
        private boolean finish(Pos target,String name,boolean arrival) {
            if (!canLand(target)) {
                if (arrival) return land(world.spawn,"");
                return fail("落点不安全或目标区域受限。");
            }
            var ok=land(target,name);
            if (arrival) previous=null;
            return ok;
        }
        boolean land(Pos target,String name) {
            if (!canLand(target)) return fail("落点不安全或目标区域受限。");
            if (canLand(p.getPosition())) previous=p.getPosition();
            cancel();
            warpName=name;
            u.closePanel();
            p.setVelocity(Vec.ZERO);
            p.teleport(target);
            transfers++;
            return true;
        }
        void cancel() {
            pending=null;
            confirming=false;
            loading=false;
            request++;
        }
        boolean move(Pos target) {
            if (plan.regions().areas().isEmpty()) return true;
            var areas=at(target);
            if (!permitted(areas)) {
                if (now()>=remind) { remind=now()+1500;fail("无权进入此区域。"); }
                return false;
            }
            if (pending!=null && !areas.contains(pending)) cancel();
            return true;
        }
        private void updateRegions(long time) {
            var pos=p.getPosition();
            var next=at(pos);
            if (!permitted(next)) {
                cancel();
                p.teleport(world.spawn);
                return;
            }
            checked=pos;
            lastCheck=time;
            if (inside.equals(next)) return;
            var old=inside;
            inside=next;
            if (pending!=null && !inside.contains(pending)) cancel();
            boolean hide=!inside.isEmpty() && inside.stream().anyMatch(a->a.flags().containsKey("hide-players")) && flag("hide-players");
            if (hide!=hidden) { hidden=hide;u.refreshVisibility(); }
            if (!flag("pose") || !flag("players")) host.extensions.each(ext->ext.reset(p));
            u.view.invalidate();
            barAt=0;
            for (var area:old) if (!inside.contains(area)) {
                stayTimes.remove(area.id());
                if (area.leave()!=null) u.start(area.leave(),false,"region-leave",area.id());
            }
            Area top=portal();
            if (pending!=null && pending!=top) cancel();
            for (var area:inside) if (!old.contains(area)) {
                visits++;
                if (area.stay()!=null) stayTimes.put(area.id(),time+area.interval());
                if (area.enter()!=null) u.start(area.enter(),false,"region-enter",area.id());
                if (area==top && time>=portalReady) begin(area,time);
            }
        }
        private Area portal() {
            for (var a:inside) if (a.portal()!=null) return a;
            return null;
        }
        private void begin(Area area,long time) {
            if (!allowed(area.portal().permission())) { fail("没有使用此传送门的权限。");return; }
            pending=area;
            confirming=area.portal().confirm();
            due=time+(confirming?15000:area.portal().countdown());
            remind=0;
            if (confirming) p.sendMessage(Component.text("点击确认传送或输入 /portal confirm，15 秒内有效。")
                    .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/portal confirm")));
        }
        private void portal(long time) {
            var area=pending;
            var gate=area.portal();
            if (!allowed(gate.permission()) || !permitted(inside) || !at(p.getPosition()).contains(area)) { cancel();return; }
            if (time<due) {
                if (!confirming && time>=remind) {
                    remind=time+500;
                    u.inbox.effect("actionbar",Component.text("传送倒计时 "+((due-time+999)/1000)+" 秒 · 离开可取消"),650);
                }
                return;
            }
            if (confirming) { cancel();return; }
            pending=null;
            portalReady=time+gate.cooldown();
            switch (gate.kind()) {
                case "warp" -> warp(gate.target());
                case "action" -> u.start(gate.target(),false,"portal",area.id());
                case "server" -> host.network.connect(p,gate.target());
                case "group" -> host.network.group(p,gate.target());
                default -> throw new IllegalStateException();
            }
        }

        private void launch(double forward,double up,long cooldown) {
            launchReady=now()+cooldown;
            usedJump=true;
            p.setVelocity(new Pos(0,0,0,p.getPosition().yaw(),0).direction().mul(forward).withY(up));
            jumps++;
        }
        private boolean flightAllowed() {
            boolean base=flight;
            for (var a:inside) if (a.flags().containsKey("flight")) { base=a.flags().get("flight");break; }
            return p.getGameMode()==GameMode.SPECTATOR || base && allowed(plan.movement().flightPermission());
        }
        private boolean jumpAllowed() {
            var m=plan.movement();
            return m.doubleJump() && flag("jump") && allowed(m.jumpPermission()) && p.getVehicle()==null;
        }
        boolean interceptFlight(boolean on) {
            if (flightAllowed()) return false;
            if (on && p.isAllowFlying() && jumpAllowed() && !usedJump && now()>=launchReady) {
                var m=plan.movement();
                launch(m.forward(),m.up(),m.cooldown());
            }
            p.setFlying(false);
            p.setAllowFlying(false);
            return true;
        }
        private void movement(long time) {
            var m=plan.movement();
            boolean flyingAllowed=flightAllowed();
            if (!flyingAllowed && p.isFlying()) p.setFlying(false);
            if (usedJump && p.isOnGround() && time>=launchReady) usedJump=false;
            boolean ability=flyingAllowed || !usedJump && jumpAllowed() && time>=launchReady;
            if (ability!=p.isAllowFlying()) p.setAllowFlying(ability);
            if (m.pads().isEmpty() || !p.isOnGround() || p.isFlying() || p.getVehicle()!=null || time<launchReady || !flag("jump")) return;
            var here=p.getPosition().sub(0,1,0);
            for (var pad:m.pads()) if (here.sameBlock(LobbyWorld.pos(pad.point())) && allowed(pad.permission())) {
                launch(pad.forward(),pad.up(),pad.cooldown());
                break;
            }
        }
        private void display(long time) {
            Bar next=plan.bar();
            for (var a:inside) if (a.bar()!=null) { next=a.bar();break; }
            if (next!=style) { hide();style=next;frame=0;barAt=0; }
            if (style==null || time<barAt) return;
            barAt=time+style.interval();
            var text=u.render(style.frames().get(frame));
            frame=(frame+1)%style.frames().size();
            if (bar==null) {
                bar=BossBar.bossBar(text,1,BossBar.Color.valueOf(style.color()),BossBar.Overlay.PROGRESS);
                p.showBossBar(bar);
            } else if (!text.equals(bar.name())) bar.name(text);
        }
        private void hide() {
            if (bar!=null && p.isOnline()) p.hideBossBar(bar);
            bar=null;
        }
        void command(String command,String arg) {
            switch (command) {
                case "warp","warps" -> {
                    if (arg.isEmpty() || command.equals("warps")) p.sendMessage("可用传送点 "+warps());
                    else warp(arg);
                }
                case "back" -> back();
                case "portal" -> {
                    if (arg.equals("cancel")) { cancel();p.sendMessage("传送已取消。"); }
                    else if (arg.equals("confirm") && confirming && pending!=null && now()<due) {
                        confirming=false;
                        due=now()+pending.portal().countdown();
                    } else p.sendMessage("没有等待确认的传送。");
                }
                case "fly" -> {
                    if (!flightAllowed()) { fail("此处未开放飞行。");return; }
                    p.setAllowFlying(true);
                    p.setFlying(!p.isFlying());
                    p.sendMessage(p.isFlying()?"飞行已开启。":"飞行已关闭。");
                }
                case "region" -> {
                    if (arg.startsWith("preview ") && plan.regions().areas().containsKey(arg.substring(8))) {
                        preview=arg.substring(8);
                        previewUntil=now()+10000;
                        p.sendMessage("预览区域 "+preview);
                    } else if (arg.equals("list")) p.sendMessage("区域 "+plan.regions().areas().keySet());
                    else p.sendMessage("当前位置 "+p.getPosition()+" 区域 "+names()+" · list / preview <id>");
                }
                case "world" -> p.sendMessage("地图 "+world.settings.source()+" 区块 "+world.instance.getChunks().size()+
                        " 常驻 "+world.permanent()+" 场景 "+world.pinned()+" 已卸载 "+world.unloaded()+
                        " 边界半径 "+world.settings.radius()+" 时间 "+world.instance.getTime()+" 天气 "+host.displays.weather());
                default -> throw new IllegalArgumentException(command);
            }
        }
        private void preview(long time) {
            var area=plan.regions().areas().get(preview);
            if (time>=previewUntil || !u.allowed("fcl.region.inspect") || area==null) { preview=null;return; }
            if (time<nextPreview || host.pressure.level()>0) return;
            nextPreview=time+700;
            var s=area.shape();
            double y=Math.clamp(p.getPosition().y()+0.5,s.bottom(),s.top());
            for (int i=0;i<40;i++) {
                double a=i*Math.PI/20,dx=Math.cos(a),dz=Math.sin(a);
                double x=(s.left()+s.right())/2,z=(s.back()+s.front())/2;
                double r=(s.right()-s.left())/2;
                if (s.type().equals("polygon")) {
                    int n=s.polygon().size();
                    double v=i*n/40.0;
                    var first=s.polygon().get((int)v);var last=s.polygon().get(((int)v+1)%n);
                    x=first.x()+(last.x()-first.x())*(v-(int)v);
                    z=first.z()+(last.z()-first.z())*(v-(int)v);
                } else if (s.type().equals("cuboid")) {
                    double scale=Math.max(Math.abs(dx),Math.abs(dz));
                    x+=r*dx/scale;z+=(s.front()-s.back())*dz/scale/2;
                } else {
                    if (s.type().equals("sphere")) y=(s.bottom()+s.top())/2;
                    x+=dx*r;z+=dz*r;
                }
                p.sendPacket(new ParticlePacket(Particle.END_ROD,x,y,z,0f,0f,0f,0,1));
            }
        }
        void pulse(long time) {
            if (!plan.regions().areas().isEmpty() && (checked==null || !p.getPosition().samePoint(checked)
                    || time-lastCheck>=500)) updateRegions(time);
            if (!stayTimes.isEmpty()) for (var a:inside) if (a.stay()!=null && time>=stayTimes.getOrDefault(a.id(),Long.MAX_VALUE)) {
                stayTimes.put(a.id(),time+a.interval());
                u.start(a.stay(),false,"region-stay",a.id());
            }
            if (pending!=null) portal(time);
            if (preview!=null) preview(time);
            movement(time);
            display(time);
        }
        void reset(boolean reload) {
            cancel();
            preview=null;
            stayTimes.clear();
            inside=List.of();
            checked=null;
            if (reload) {
                var current=at(p.getPosition());
                if (permitted(current)) {
                    inside=current;
                    checked=p.getPosition();
                    lastCheck=now();
                    for (var area:inside) if (area.stay()!=null) stayTimes.put(area.id(),now()+area.interval());
                }
            }
            boolean hide=!inside.isEmpty() && inside.stream().anyMatch(a->a.flags().containsKey("hide-players")) && flag("hide-players");
            if (hide!=hidden) { hidden=hide;u.refreshVisibility(); }
            u.view.invalidate();
            hide();
            style=null;
            p.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(plan.movement().speed());
            p.setFlyingSpeed((float)plan.movement().flySpeed());
        }
        void close() {
            cancel();
            hide();
            if (plan.arrival().mode().equals("last") && canLand(p.getPosition())) {
                Pos pos=p.getPosition();
                try { u.save("hub_position",mapKey()+","+pos.x()+","+pos.y()+","+pos.z()+","+pos.yaw()+","+pos.pitch()); }
                catch (RuntimeException ex) { Lobby.CONTROL.warn("未能保存最后位置 {}",p.getUuid()); }
            }
        }
    }
}
