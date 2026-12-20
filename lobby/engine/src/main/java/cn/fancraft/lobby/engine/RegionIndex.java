package cn.fancraft.lobby.engine;

import java.util.*;
import static cn.fancraft.lobby.engine.HubPlan.*;

/** Immutable spatial index. Only areas intersecting the player's chunk are candidates. */
public final class RegionIndex {
    public record Vertex(double x,double z) {}
    public record Shape(String type,double left,double right,double bottom,double top,double back,double front,List<Vertex> polygon) {
        public boolean contains(double x,double y,double z) {
            if (x<left || x>right || y<bottom || y>top || z<back || z>front) return false;
            if (type.equals("cuboid")) return true;
            if (type.equals("polygon")) {
                boolean in=false;
                for (int i=0,j=polygon.size()-1;i<polygon.size();j=i++) {
                    Vertex a=polygon.get(i),b=polygon.get(j);
                    double side=(x-a.x)*(b.z-a.z)-(z-a.z)*(b.x-a.x);
                    if (Math.abs(side)<1e-8 && (x-a.x)*(x-b.x)<=0 && (z-a.z)*(z-b.z)<=0) return true;
                    if ((a.z>z)!=(b.z>z) && x<(b.x-a.x)*(z-a.z)/(b.z-a.z)+a.x) in=!in;
                }
                return in;
            }
            double dx=x-(left+right)/2,dz=z-(back+front)/2,r=(right-left)/2;
            double dy=type.equals("sphere")?y-(bottom+top)/2:0;
            return dx*dx+dy*dy+dz*dz<=r*r;
        }
        static Shape read(Fields f) {
            String type=f.or("type","cuboid");
            return switch(type) {
                case "cuboid" -> {
                    var min=point(f.take("min"));
                    var max=point(f.take("max"));
                    yield new Shape(type,min.x(),max.x(),min.y(),max.y(),min.z(),max.z(),List.of());
                }
                case "sphere","cylinder" -> {
                    var center=point(f.take("center"));
                    double r=f.number("radius");
                    double bottom=type.equals("sphere")?center.y()-r:center.y();
                    double top=type.equals("sphere")?center.y()+r:center.y()+f.number("height");
                    yield new Shape(type,center.x()-r,center.x()+r,bottom,top,center.z()-r,center.z()+r,List.of());
                }
                case "polygon" -> {
                    var vertices=new ArrayList<Vertex>();
                    double left=Double.POSITIVE_INFINITY,right=-left,back=left,front=right;
                    for (var v:f.list("points")) {
                        if (!(v instanceof List<?> pair) || pair.size()!=2) throw f.bad("顶点需要 [x,z]");
                        var p=point(List.of(pair.get(0),0,pair.get(1)));
                        vertices.add(new Vertex(p.x(),p.z()));
                        left=Math.min(left,p.x());right=Math.max(right,p.x());
                        back=Math.min(back,p.z());front=Math.max(front,p.z());
                    }
                    double area=0;
                    for (int i=0,j=vertices.size()-1;i<vertices.size();j=i++) {
                        var a=vertices.get(i);var b=vertices.get(j);
                        area+=a.x*b.z-a.z*b.x;
                    }
                    if (vertices.size()<3 || vertices.size()>32 || Math.abs(area)<1e-6) throw f.bad("多边形需要 3～32 个有效顶点");
                    yield new Shape(type,left,right,f.number("min-y"),f.number("max-y"),back,front,List.copyOf(vertices));
                }
                default -> throw f.bad("未知区域类型 "+type);
            };
        }
    }
    public record Portal(String kind,String target,long countdown,long cooldown,String permission,boolean confirm) {}
    public record Area(String id,Shape shape,int priority,String permission,Map<String,Boolean> flags,
                       String enter,String leave,String stay,long interval,Portal portal,TravelPlan.Bar bar) {}
    private final Map<Long,List<Area>> index;
    private final Map<String,Area> areas;
    public Map<String,Area> areas() { return areas; }
    private static int chunk(double n) { return (int)Math.floor(n/16); }
    private static long key(int x,int z) { return ((long)x<<32) ^ (z&0xffffffffL); }
    public List<Area> at(double x,double y,double z) {
        if (areas.isEmpty()) return List.of();
        var candidates=index.get(key(chunk(x),chunk(z)));
        if (candidates==null) return List.of();
        List<Area> result=null;
        for (Area a:candidates) if (a.shape.contains(x,y,z)) {
            if (result==null) result=new ArrayList<>();
            result.add(a);
        }
        return result==null?List.of():List.copyOf(result);
    }
    private static String action(Fields f,String name,Program program) {
        if (!f.has(name)) return null;
        String id=f.string(name);
        if (!program.groups().containsKey(id)) throw f.bad("未知动作 "+id);
        return id;
    }
    private static Portal portal(Fields f,Map<String,TravelPlan.Warp> warps,Program program) {
        String kind=f.string("type"),target=f.string("target");
        switch (kind) {
            case "warp" -> { if (!warps.containsKey(target)) throw f.bad("未知传送点 "+target); }
            case "action" -> { if (!program.groups().containsKey(target)) throw f.bad("未知动作 "+target); }
            case "server","group" -> TravelPlan.id(target);
            default -> throw f.bad("未知传送门类型");
        }
        var portal=new Portal(kind,target,TravelPlan.time(f,"countdown",0,100,60000),
                TravelPlan.time(f,"cooldown",3000,500,300000),f.has("permission")?f.node():null,f.flag("confirm"));
        f.done();
        return portal;
    }
    RegionIndex(Fields root,World world,Map<String,TravelPlan.Warp> warps,Program program) {
        Map<String,Area> byName=new TreeMap<>();
        Map<Long,List<Area>> chunks=new HashMap<>();
        int cells=0;
        var defs=TravelPlan.entries(root,"regions",256);
        for (var entry:defs.entrySet()) {
            String id=TravelPlan.id(entry.getKey());
            var f=new Fields(entry.getValue(),"region/"+id);
            var s=Shape.read(f);
            if (!(s.left<s.right && s.bottom<s.top && s.back<s.front)
                    || !world.inside(s.left,s.bottom,s.back) || !world.inside(s.right,s.top,s.front))
                throw f.bad("区域越界或尺寸无效");
            var flags=new HashMap<String,Boolean>();
            for (String k:List.of("flight","jump","pose","items","npc","players","blocks","hide-players"))
                if (f.has(k)) flags.put(k,f.flag(k));
            var area=new Area(id,s,TravelPlan.integer(f,"priority",0,0,1000),f.has("permission")?f.node():null,
                    Map.copyOf(flags),action(f,"enter",program),action(f,"leave",program),action(f,"stay",program),
                    TravelPlan.time(f,"interval",5000,1000,86400000),
                    f.has("portal")?portal(new Fields(f.take("portal"),id+"/portal"),warps,program):null,
                    TravelPlan.bar(f));
            f.done();
            if ((area.permission!=null || area.portal!=null) && s.contains(world.spawn().x(),world.spawn().y(),world.spawn().z()))
                throw f.bad("安全出生点不能位于受限区域或传送门内");
            byName.put(id,area);
            for (int x=chunk(s.left);x<=chunk(s.right);x++) for (int z=chunk(s.back);z<=chunk(s.front);z++) {
                if (++cells>16384) throw f.bad("区域索引超过 16384 项，请缩小范围");
                chunks.computeIfAbsent(key(x,z),k->new ArrayList<>()).add(area);
            }
        }
        root.done();
        var order=Comparator.comparingInt(Area::priority).reversed().thenComparing(Area::id);
        chunks.replaceAll((k,v)->v.stream().sorted(order).toList());
        areas=Collections.unmodifiableMap(byName);
        index=Map.copyOf(chunks);
    }
}
