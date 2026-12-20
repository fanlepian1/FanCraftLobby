package cn.fancraft.lobby.engine;

import java.io.IOException;
import java.util.*;
import static cn.fancraft.lobby.engine.HubPlan.*;

public record TravelPlan(Map<String,Warp> warps,RegionIndex regions,Arrival arrival,Movement movement,
                         Bar bar,long cooldown,boolean back,String boundary,Map<String,Boolean> interactions) {
    public record Warp(Point point,String permission,long cooldown,Program.Rule condition) {}
    public record Arrival(String mode,int radius,Map<String,Integer> weights,String first,Map<String,String> returns) {}
    public record Bar(List<Template> frames,String color,long interval) {}
    public record Pad(Point point,double forward,double up,long cooldown,String permission) {}
    public record Movement(double speed,double flySpeed,boolean doubleJump,double forward,double up,long cooldown,
                           String jumpPermission,String flightPermission,List<Pad> pads) {}
    static Map<String,Object> entries(Fields f,String key,int max) {
        if (!f.has(key)) return Map.of();
        var entries=new Fields(f.take(key),key).all();
        if (entries.size()>max) throw f.bad(key+" 最多 "+max+" 项");
        return entries;
    }
    static String id(String name) {
        if (!name.matches("[a-z][a-z0-9_-]{0,31}")) throw new IllegalArgumentException("无效 ID "+name);
        return name;
    }
    static int integer(Fields f,String key,int fallback,int low,int high) {
        if (!f.has(key)) return fallback;
        if (f.take(key) instanceof Integer n && n>=low && n<=high) return n;
        throw f.bad(key+" 范围 "+low+"～"+high);
    }
    private static double bounded(Fields f,String key,double fallback,double low,double high) {
        double value=f.has(key)?f.number(key):fallback;
        if (value<low || value>high) throw f.bad(key+" 范围 "+low+"～"+high);
        return value;
    }
    static long time(Fields f,String key,long fallback,long low,long high) {
        if (!f.has(key)) return fallback;
        long value=f.millis(key);
        if (value<low || value>high) throw f.bad(key+" 时长越界");
        return value;
    }
    static Bar bar(Fields root) {
        if (!root.has("bossbar")) return null;
        var f=new Fields(root.take("bossbar"),"bossbar");
        var frames=new ArrayList<Template>();
        for (var frame:f.list("frames")) {
            if (!(frame instanceof String text) || text.isBlank() || text.length()>512 || frames.size()>=32)
                throw f.bad("最多 32 个文本帧，每帧 1～512 字");
            frames.add(new Template(text));
        }
        String color=f.or("color","BLUE");
        if (!Set.of("BLUE","GREEN","PINK","PURPLE","RED","WHITE","YELLOW").contains(color)) throw f.bad("无效颜色");
        var bar=new Bar(List.copyOf(frames),color,time(f,"interval",2000,500,60000));
        f.done();
        return bar;
    }
    private static Movement movement(Fields f,World world) {
        List<Pad> pads=new ArrayList<>();
        if (f.has("pads")) for (var raw:f.list("pads")) {
            var pad=new Fields(raw,"movement/pads");
            pads.add(new Pad(check(world,point(pad.take("position"))),bounded(pad,"forward",12,0,40),
                    bounded(pad,"up",12,1,30),time(pad,"cooldown",1500,500,60000),pad.has("permission")?pad.node():null));
            pad.done();
        }
        var jump=new Fields(f.has("double-jump")?f.take("double-jump"):Map.of(),"double-jump");
        var m=new Movement(bounded(f,"walk-speed",0.1,0.01,0.5),bounded(f,"fly-speed",0.05,0.01,0.3),jump.flag("enabled"),
                bounded(jump,"forward",9,0,40),bounded(jump,"up",9,1,30),time(jump,"cooldown",1200,500,60000),
                jump.has("permission")?jump.node():null,f.has("permission")?f.node():null,List.copyOf(pads));
        jump.done();
        f.done();
        return m;
    }
    private static String warp(Object raw,Map<String,Warp> warps) {
        if (!(raw instanceof String key) || !warps.containsKey(key)) throw new IllegalArgumentException("未知传送点 "+raw);
        return key;
    }
    private static Arrival arrival(Fields f,Map<String,Warp> warps) {
        String mode=f.or("mode","legacy");
        if (!Set.of("legacy","fixed","random","weighted","radius","last").contains(mode)) throw f.bad("无效出生策略");
        var weights=new TreeMap<String,Integer>();
        entries(f,"weights",128).forEach((key,value)->{
            if (!(value instanceof Integer weight) || weight<1 || weight>1000) throw f.bad("权重须为 1～1000");
            weights.put(warp(key,warps),weight);
        });
        if (mode.equals("weighted") && weights.isEmpty()) throw f.bad("加权出生需要 weights");
        var returns=new HashMap<String,String>();
        entries(f,"returns",128).forEach((server,value)->returns.put(id(server),warp(value,warps)));
        var arrival=new Arrival(mode,integer(f,"radius",6,1,64),Collections.unmodifiableMap(weights),
                f.has("first")?warp(f.take("first"),warps):null,Map.copyOf(returns));
        f.done();
        return arrival;
    }
    private static Fields optional(Map<String,String> root,String id) throws IOException {
        return root.containsKey("modules/"+id+"/config.yml")?section(root,id):new Fields(Map.of(),id);
    }
    public static TravelPlan read(Map<String,String> root,Program program,World world) throws IOException {
        return ScopedValue.where(Template.FORMULAS,program::requireFormula).call(()->{
            var f=optional(root,"travel");
            var conditions=new Conditions(program.conditions(),program.items().keySet());
            long cooldown=time(f,"cooldown",1000,250,300000);
            var warps=new TreeMap<String,Warp>();
            entries(f,"warps",128).forEach((name,raw)->{
                var w=new Fields(raw,"travel/warps/"+name);
                warps.put(id(name),new Warp(check(world,point(w.take("position"))),w.has("permission")?w.node():null,
                        time(w,"cooldown",cooldown,250,300000),w.has("condition")?conditions.compile(w.take("condition"),0):null));
                w.done();
            });
            for (String key:program.warpTargets()) warp(key,warps);
            var a=arrival(new Fields(f.has("arrival")?f.take("arrival"):Map.of(),"arrival"),warps);
            var regions=new RegionIndex(optional(root,"region"),world,warps,program);
            var motion=movement(optional(root,"movement"),world);
            String boundary=f.or("boundary","spawn");
            if (!Set.of("spawn","stop").contains(boundary)) throw f.bad("boundary 应为 spawn 或 stop");
            var flags=new Fields(f.has("interactions")?f.take("interactions"):Map.of(),"interactions");
            var interactions=new HashMap<String,Boolean>();
            for (var name:List.of("items","npc","players","blocks","pose","jump"))
                if (flags.has(name)) interactions.put(name,flags.flag(name));
            flags.done();
            var plan=new TravelPlan(Collections.unmodifiableMap(warps),regions,a,motion,bar(f),cooldown,
                    !f.has("back") || f.flag("back"),boundary,Map.copyOf(interactions));
            f.done();
            return plan;
        });
    }
}
