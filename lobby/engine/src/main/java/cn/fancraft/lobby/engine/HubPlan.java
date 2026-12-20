package cn.fancraft.lobby.engine;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** 大厅资源的不可变快照。世界、场景和保护规则重启生效，菜单与快捷栏可整体替换。 */
public record HubPlan(World world,Protection protection,Map<String,Npc> npcs,Map<String,DisplayPlan.Label> labels,
                      Map<String,Menu> menus,String main,Map<Integer,Icon> hotbar,List<Bar> profiles,int selected,
                      String visibility) {
    public static final List<String> FILES=List.of("world","protection","npc","hologram","menu","hotbar","visibility");
    public record Point(double x,double y,double z,float yaw,float pitch) {}
    public record World(String source,Point spawn,List<Point> alternatives,int radius,int bottom,int top,int rescue,
                        int warmup,int idle,int time,int decorations) {
        public World(String source,Point spawn,List<Point> alternatives,int radius,int bottom,int top,int rescue,
                     int warmup,int idle,int time) {
            this(source,spawn,alternatives,radius,bottom,top,rescue,warmup,idle,time,0);
        }
        public boolean inside(double x,double y,double z) {
            return y>=bottom && y<=top && Math.abs(x-spawn.x())<=radius && Math.abs(z-spawn.z())<=radius;
        }
    }
    public record Protection(String mode,boolean flight,boolean collision,int health,int food,int level,boolean extinguish) {
        public Protection(String mode,boolean flight,boolean collision) { this(mode,flight,collision,20,20,0,true); }
    }
    public record Skin(String name,UUID uuid,String textures,String signature,String png,String cape,boolean slim) {}
    public record Npc(String type,Point pos,String name,Skin skin,double distance,long cooldown,Map<String,String> actions,NpcStyle style) {}
    public record Guard(Object source,Program.Rule rule) {
        @Override public boolean equals(Object other) { return other instanceof Guard g && source.equals(g.source); }
        @Override public int hashCode() { return source.hashCode(); }
    }
    public record Bar(Guard condition,Map<Integer,Icon> slots) {}
    public record Binding(String action,Guard guard,long cooldown) {}
    public record Icon(String item,Map<String,Binding> actions,Guard guard,List<Icon> states,
                       List<String> frames,long interval,String keywords,String provider) {}
    public record Pages(List<Integer> slots,List<Icon> entries,Icon empty,boolean remember,String provider) {}
    public record Form(String submit,int limit,String format,String fallback,String search) {}
    public record Menu(String type,int size,Template title,String permission,Map<Integer,Icon> slots,int timeout,
                       Guard guard,Map<String,Binding> events,Pages pages,Form form) {}

    public boolean restartRequired(HubPlan next) {
        return !world.equals(next.world) || !protection.equals(next.protection) || !visibility.equals(next.visibility);
    }

    public static HubPlan read(Map<String,String> root,Program program) throws IOException {
        var sections=new HashMap<String,Fields>();
        for (String module:FILES) {
            sections.put(module,section(root,module));
        }
        return ScopedValue.where(Template.FORMULAS,program::requireFormula).call(()->parse(sections,program));
    }

    static Fields section(Map<String,String> root,String module) throws IOException {
            String file="modules/"+module+"/config.yml";
            String source=root.get(file);
            if (source==null) throw new IOException("缺少 "+file);
            var options=new LoaderOptions();
            options.setAllowDuplicateKeys(false);
            options.setMaxAliasesForCollections(0);
            options.setNestingDepthLimit(12);
            Object data;
            try { data=new Yaml(new SafeConstructor(options)).load(source); }
            catch (RuntimeException ex) { throw new IllegalArgumentException(file+" YAML 解析失败"); }
            var f=new Fields(data,file);
            if (!Integer.valueOf(1).equals(f.take("config-version"))) throw f.bad("版本应为 1");
            return f;
    }

    private static int number(Fields f,String key,int min,int max) {
        if (f.take(key) instanceof Integer n && n>=min && n<=max) return n;
        throw f.bad(key+" 应为整数 "+min+"～"+max);
    }
    static Point point(Object raw) {
        if (!(raw instanceof List<?> list) || list.size()!=3 && list.size()!=5)
            throw new IllegalArgumentException("坐标需要 [x,y,z] 或 [x,y,z,yaw,pitch]");
        double[] v=new double[5];
        for (int i=0;i<list.size();i++) {
            if (!(list.get(i) instanceof Number n) || !Double.isFinite(n.doubleValue()))
                throw new IllegalArgumentException("坐标必须为有限数值");
            v[i]=n.doubleValue();
        }
        if (Math.abs(v[0])>29_999_000 || Math.abs(v[2])>29_999_000 || v[1]< -63 || v[1]>318
                || Math.abs(v[3])>360 || Math.abs(v[4])>90) throw new IllegalArgumentException("坐标或朝向越界");
        return new Point(v[0],v[1],v[2],(float)v[3],(float)v[4]);
    }
    static Point check(World world,Point pos) {
        if (!world.inside(pos.x(),pos.y(),pos.z()) || pos.y()<=world.rescue())
            throw new IllegalArgumentException("场景坐标超出范围 "+pos);
        return pos;
    }
    private static Map<String,Object> entries(Fields f,String key,String kind,int limit) {
        var map=new Fields(f.take(key),key).all();
        if (map.size()>limit) throw f.bad(key+" 超出 "+limit+" 项");
        for (String id:map.keySet()) if (!id.matches("fcl:"+kind+"/[a-z][a-z0-9_/-]{0,63}"))
            throw f.bad("无效资源 ID "+id);
        return map;
    }
    private static Map<String,String> bindings(Fields f,Program program) {
        var actions=new HashMap<String,String>();
        for (String click:List.of("click","left","right","shift-left","shift-right")) {
            if (!f.has(click)) continue;
            String action=f.string(click);
            if (!program.groups().containsKey(action)) throw f.bad("未知动作 "+action);
            actions.put(click,action);
        }
        return Map.copyOf(actions);
    }
    private static HubPlan parse(Map<String,Fields> sections,Program program) {
        var w=sections.get("world");
        String source=w.string("source");
        if (!source.equals("generated") && !source.matches("[a-zA-Z0-9_-]{1,48}")) throw w.bad("地图必须是 worlds 下的目录名");
        Point spawn=point(w.take("spawn"));
        var alternatives=w.has("alternatives")?w.list("alternatives").stream().map(HubPlan::point).toList():List.<Point>of();
        var world=new World(source,spawn,alternatives,number(w,"radius",4,1000000),number(w,"min-y",-64,317),
                number(w,"max-y",-62,319),number(w,"rescue-y",-64,317),number(w,"warmup",0,4),
                number(w,"idle-seconds",5,600),number(w,"time",0,23999),w.has("decoration-limit")?number(w,"decoration-limit",0,512):0);
        check(world,spawn);
        if (source.equals("generated") && spawn.y()!=Math.floor(spawn.y())) throw w.bad("生成平台出生高度应为整数");
        if (alternatives.size()>16) throw w.bad("备选出生点最多 16 个");
        for (var pos:alternatives) check(world,pos);
        var protect=sections.get("protection");
        String mode=protect.string("game-mode");
        if (!Set.of("ADVENTURE","SURVIVAL","CREATIVE","SPECTATOR").contains(mode)) throw protect.bad("未知游戏模式");
        var protection=new Protection(mode,protect.flag("allow-flight"),protect.flag("collision"),
                TravelPlan.integer(protect,"health",20,1,20),TravelPlan.integer(protect,"food",20,0,20),
                TravelPlan.integer(protect,"level",0,0,10000),!protect.has("extinguish") || protect.flag("extinguish"));
        var npcs=new HashMap<String,Npc>();
        entries(sections.get("npc"),"npcs","npc",128).forEach((id,raw) -> {
            var f=new Fields(raw,id);
            String type=f.string("type");
            if (!Set.of("mannequin","villager","armor_stand","allay","cat","interaction","item_display","block_display","text_display").contains(type))
                throw f.bad("未知 NPC 类型");
            Point pos=check(world,point(f.take("position")));
            String name=f.string("name");
            var title=new Template(name);
            if (!title.dependencies().isEmpty()) throw f.bad("NPC 名称只允许静态文本");
            double distance=f.number("distance");
            if (distance<=0 || distance>8) throw f.bad("交互距离范围 (0,8]");
            long cooldown=f.millis("cooldown");
            Skin skin=null;
            if (f.has("skin")) {
                if (!type.equals("mannequin")) throw f.bad("仅 mannequin 支持皮肤");
                var profile=new Fields(f.take("skin"),id+"/skin");
                String username=profile.or("name",null);
                String uuid=profile.or("uuid",null);
                String texture=profile.or("textures",null);
                String signature=profile.or("signature",null);
                String png=NpcStyle.image(profile,"png"),cape=NpcStyle.image(profile,"cape");
                boolean slim=profile.flag("slim");
                profile.done();
                if (png!=null && username==null && uuid==null && texture==null) username="Steve";
                if (slim && png==null) throw f.bad("slim 须配合 png");
                if ((username==null?0:1)+(uuid==null?0:1)+(texture==null?0:1)!=1 ||
                        (signature==null)!=(texture==null)) throw f.bad("皮肤须选择名称、UUID 或带签名的 textures");
                if (username!=null && !username.matches("[A-Za-z0-9_]{1,16}")) throw f.bad("无效皮肤名");
                if (uuid!=null && !UUID.fromString(uuid).toString().equalsIgnoreCase(uuid)) throw f.bad("无效皮肤 UUID");
                if (texture!=null) {
                    Base64.getDecoder().decode(texture);
                    Base64.getDecoder().decode(signature);
                }
                skin=new Skin(username,uuid==null?null:UUID.fromString(uuid),texture,signature,png,cape,slim);
            }
            npcs.put(id,new Npc(type,pos,name,skin,distance,cooldown,bindings(f,program),NpcStyle.parse(f,type,world,pos,program)));
            f.done();
        });
        if (npcs.values().stream().filter(n->!n.style().route().isEmpty()).count()>16)
            throw new IllegalArgumentException("最多 16 个巡逻 NPC");
        var display=new DisplayPlan(program);
        var labels=new HashMap<String,DisplayPlan.Label>();
        entries(sections.get("hologram"),"holograms","hologram",128).forEach((id,raw) -> {
            var f=new Fields(raw,id);
            Point pos=check(world,point(f.take("position")));
            labels.put(id,display.label(f,pos,npcs.keySet()));
        });
        var menu=sections.get("menu");
        var compiler=new MenuCompiler(menu,program);
        var menus=new HashMap<String,Menu>();
        entries(menu,"menus","menu",128).forEach((id,raw) -> menus.put(id,menu(id,compiler.resolve(raw,id),compiler)));
        for (var m:menus.values()) if (m.form()!=null) {
            var form=m.form();
            if (form.search()!=null && (!menus.containsKey(form.search()) || menus.get(form.search()).pages()==null))
                throw menu.bad("搜索目标必须是分页菜单");
            if (form.fallback()!=null && (!menus.containsKey(form.fallback()) || menus.get(form.fallback()).form()!=null))
                throw menu.bad("备用菜单必须为常规容器");
        }
        String main=menu.string("main");
        if (!menus.containsKey(main)) throw menu.bad("主菜单缺失 "+main);
        for (String target:program.menuTargets()) if (!menus.containsKey(target)) throw menu.bad("未知菜单 "+target);
        var hot=sections.get("hotbar");
        int selected=number(hot,"selected",1,9)-1;
        var bar=compiler.bar(hot);
        var profiles=new ArrayList<Bar>();
        if (hot.has("profiles")) for (Object raw:hot.list("profiles")) {
            var profile=new Fields(raw,"hotbar/profile");
            var guard=compiler.guard(profile);
            if (guard==null || profiles.size()>=16) throw profile.bad("最多 16 个方案，须指定 condition");
            profiles.add(new Bar(guard,compiler.bar(profile)));
            profile.done();
        }
        String visibility=sections.get("visibility").string("default");
        if (!Set.of("all","hidden","admins").contains(visibility)) throw new IllegalArgumentException("无效显隐模式");
        sections.values().forEach(Fields::done);
        return new HubPlan(world,protection,Map.copyOf(npcs),Map.copyOf(labels),Map.copyOf(menus),
                main,bar,List.copyOf(profiles),selected,visibility);
    }

    private static Menu menu(String id,Object raw,MenuCompiler compiler) {
        var f=new Fields(raw,id);
        String type=f.or("type","chest");
        int size=switch (type) {
            case "chest" -> number(f,"rows",1,6)*9;
            case "hopper" -> 5;
            case "anvil" -> 3;
            case "sign","book","dialog" -> 0;
            case "dispenser" -> 9;
            default -> throw f.bad("未知菜单类型");
        };
        int width=type.equals("dispenser")?3:Math.min(9,size);
        Template title=new Template(f.string("title"));
        String permission=f.has("permission")?f.node():null;
        int timeout=f.has("timeout-seconds")?number(f,"timeout-seconds",5,600):60;
        var form=compiler.form(f,type);
        if (form!=null && (f.has("layout") || f.has("slots") || f.has("fill") || f.has("pages")))
            throw f.bad("输入菜单不接受容器布局");
        var slots=new HashMap<Integer,Icon>();
        if (f.has("layout")) {
            var layout=f.list("layout");
            if (layout.size()!=size/width) throw f.bad("布局行数不匹配");
            var icons=new HashMap<String,Icon>();
            new Fields(f.take("icons"),id+"/icons").all().forEach((key,value) -> {
                if (key.length()!=1 || key.isBlank()) throw f.bad("图标符号需为单个字符");
                icons.put(key,compiler.icon(value,id));
            });
            int index=0;
            for (Object row:layout) {
                if (!(row instanceof String text) || text.length()!=width) throw f.bad("布局列数不匹配");
                for (char ch:text.toCharArray()) {
                    if (ch!=' ') {
                        Icon icon=icons.get(String.valueOf(ch));
                        if (icon==null) throw f.bad("未知图标 "+ch);
                        slots.put(index,icon);
                    }
                    index++;
                }
            }
        }
        if (f.has("slots")) new Fields(f.take("slots"),id+"/slots").all().forEach((key,value) -> {
            int index;
            if (key.matches("[0-9]{1,2}")) index=Integer.parseInt(key);
            else if (key.matches("[1-9],[1-9]")) {
                int col=key.charAt(2)-'1';
                if (col>=width) throw f.bad("列号越界 "+key);
                index=(key.charAt(0)-'1')*width+col;
            } else throw f.bad("无效槽位 "+key);
            if (index>=size || slots.putIfAbsent(index,compiler.icon(value,id))!=null)
                throw f.bad("槽位越界或重复 "+key);
        });
        var pages=compiler.pages(f,size,slots);
        if (f.has("fill")) {
            var fill=compiler.icon(f.take("fill"),id);
            for (int i=0;i<size;i++) if (pages==null || !pages.slots().contains(i)) slots.putIfAbsent(i,fill);
        }
        var result=new Menu(type,size,title,permission,Map.copyOf(slots),timeout,compiler.guard(f),
                compiler.events(f),pages,form);
        f.done();
        return result;
    }
}
