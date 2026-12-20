package cn.fancraft.lobby.engine;

import java.util.*;

/** Display configuration is compiled together with the shared templates and conditions. */
public final class DisplayPlan {
    public record Frames(List<Template> values,long interval) {
        public long next(long elapsed) { return elapsed-elapsed%interval+interval; }
        public Template at(long elapsed) { return values.get((int)(elapsed/interval%values.size())); }
    }
    public record Rank(String source,String provider,int position,Template empty) {}
    public record Line(Frames frames,HubPlan.Guard guard,Template right,Rank rank,String item) {}
    public record Sheet(String id,HubPlan.Guard guard,Frames title,List<Line> lines,boolean numbers) {}
    public record Board(boolean enabled,Sheet base,List<Sheet> profiles,long rotation) {}
    public record Banner(String id,HubPlan.Guard guard,Frames headers,Frames footers) {}
    public record Group(HubPlan.Guard guard,int priority,Template prefix,Template suffix) {}
    public record Tab(boolean enabled,Banner base,List<Banner> profiles,long rotation,Frames name,
                      List<Group> groups,List<String> sort,boolean self,boolean visibility,boolean hat) {}
    public record Label(HubPlan.Point pos,List<List<Line>> pages,int height,boolean personal,HubPlan.Guard guard,
                        double distance,double spacing,double scale,int opacity,int background,int width,
                        boolean shadow,boolean through,String facing,String align,long rotation,
                        String left,String right,long cooldown,String follow) {}

    private final Conditions conditions;
    private final Program program;
    public DisplayPlan(Program program) {
        this.program=program;
        conditions=new Conditions(program.conditions(),program.items().keySet());
    }
    private HubPlan.Guard guard(Fields f) {
        if (!f.has("condition")) return null;
        Object raw=f.take("condition");
        return new HubPlan.Guard(raw,conditions.compile(raw,0));
    }
    private static int integer(Fields f,String key,int min,int max,int fallback) {
        if (!f.has(key)) return fallback;
        if (f.take(key) instanceof Integer n && n>=min && n<=max) return n;
        throw f.bad(key+" 范围 "+min+"～"+max);
    }
    private static double decimal(Fields f,String key,double min,double max,double fallback) {
        if (!f.has(key)) return fallback;
        double n=f.number(key);
        if (n<min || n>max) throw f.bad(key+" 范围 "+min+"～"+max);
        return n;
    }
    private static long period(Fields f,String key,long fallback) {
        if (!f.has(key)) return fallback;
        long ms=f.millis(key);
        if (ms<100 || ms>3_600_000) throw f.bad(key+" 范围 100ms～1h");
        return ms;
    }
    private static long interval(Fields f) {
        return f.has("interval-seconds")?integer(f,"interval-seconds",1,300,1)*1000L:period(f,"refresh",1000);
    }
    private static Frames frames(Object source,long interval) {
        var list=source instanceof List<?> l?l:List.of(source);
        if (list.isEmpty() || list.size()>32) throw new IllegalArgumentException("动画帧数须为 1～32");
        return new Frames(list.stream().map(v->{
            if (!(v instanceof String s)) throw new IllegalArgumentException("动画帧需要文本");
            return new Template(s);
        }).toList(),interval);
    }
    private Rank rank(Fields line) {
        var f=new Fields(line.take("rank"),"rank");
        String source=f.string("source"),provider=f.or("provider",null);
        if (provider==null && !Set.of("visits","playtime","ping").contains(source))
            throw f.bad("本厅排行支持 visits、playtime 或 ping");
        if (!source.matches("[a-z][a-z0-9_]{0,47}")) throw f.bad("无效排行 ID");
        var result=new Rank(source,provider,integer(f,"position",1,50,1),new Template(f.or("empty","—")));
        f.done();
        return result;
    }
    private List<Line> lines(Fields parent,long interval,boolean board,boolean personal) {
        var list=parent.list("lines");
        if (list.size()>(board?15:8)) throw parent.bad("显示行数超限");
        var result=new ArrayList<Line>();
        for (Object raw:list) {
            var f=new Fields(raw instanceof String?Map.of("text",raw):raw,"line");
            long refresh=period(f,"refresh",interval);
            String item=!board && personal?f.or("item",null):null;
            if (item!=null && !program.items().containsKey(item)) throw f.bad("未知物品 "+item);
            var animation=frames(item!=null?"":f.take(f.has("frames")?"frames":"text"),refresh);
            if (!personal) for (var template:animation.values()) for (String key:template.dependencies())
                if (!key.equals("memory_used") && !key.equals("network_online") &&
                        !key.startsWith("server_") && !key.startsWith("group_"))
                    throw f.bad("个人占位符需要 personal: true");
            Template right=board && f.has("right")?new Template(f.string("right")):null;
            Rank ranking=personal && item==null && f.has("rank")?rank(f):null;
            result.add(new Line(animation,guard(f),right,ranking,item));
            f.done();
        }
        return List.copyOf(result);
    }
    private static String profile(Fields f,Set<String> ids) {
        String id=f.string("id");
        if (!id.matches("[a-z][a-z0-9_-]{0,31}") || !ids.add(id) || ids.size()>16)
            throw f.bad("方案 ID 无效、重复或超过 16 项");
        return id;
    }
    private Sheet sheet(Fields f,String id,long interval,boolean numbers) {
        long refresh=period(f,"refresh",interval);
        return new Sheet(id,guard(f),frames(f.take("titles"),period(f,"title-refresh",refresh)),
                lines(f,refresh,true,true),f.has("show-numbers")?f.flag("show-numbers"):numbers);
    }
    Board board(Fields f) {
        long interval=interval(f);
        var base=sheet(f,"default",interval,false);
        var profiles=new ArrayList<Sheet>();
        var ids=new HashSet<String>();
        if (f.has("profiles")) for (Object raw:f.list("profiles")) {
            var p=new Fields(raw,"scoreboard/profile");
            profiles.add(sheet(p,profile(p,ids),interval,base.numbers()));
            p.done();
        }
        var board=new Board(f.flag("enabled"),base,List.copyOf(profiles),period(f,"rotate",0));
        f.done();
        return board;
    }
    private Banner banner(Fields f,String id,long interval) {
        long refresh=period(f,"refresh",interval);
        return new Banner(id,guard(f),frames(f.take("headers"),period(f,"header-refresh",refresh)),
                frames(f.take("footers"),period(f,"footer-refresh",refresh)));
    }
    Tab tab(Fields f) {
        long interval=interval(f);
        var base=banner(f,"default",interval);
        var profiles=new ArrayList<Banner>();
        var ids=new HashSet<String>();
        if (f.has("profiles")) for (Object raw:f.list("profiles")) {
            var p=new Fields(raw,"tab/profile");
            profiles.add(banner(p,profile(p,ids),interval));
            p.done();
        }
        var groups=new ArrayList<Group>();
        if (f.has("groups")) for (Object raw:f.list("groups")) {
            var g=new Fields(raw,"tab/group");
            if (groups.size()>=32) throw g.bad("最多 32 个分组");
            groups.add(new Group(guard(g),integer(g,"priority",-10000,10000,0),
                    new Template(g.or("prefix","")),new Template(g.or("suffix",""))));
            g.done();
        }
        var sort=new ArrayList<String>();
        for (Object value:f.has("sort")?f.list("sort"):List.of("-priority","name")) {
            if (!(value instanceof String key) || !key.matches("-?(priority|name|ping|visits|playtime)") ||
                    sort.stream().anyMatch(k->k.replace("-","").equals(key.replace("-","")))) throw f.bad("无效或重复排序字段");
            sort.add(key);
        }
        var tab=new Tab(f.flag("enabled"),base,List.copyOf(profiles),period(f,"rotate",0),
                frames(f.take("name"),period(f,"name-refresh",interval)),List.copyOf(groups),List.copyOf(sort),
                f.flag("show-self"),f.flag("follow-visibility"),!f.has("show-hat") || f.flag("show-hat"));
        f.done();
        return tab;
    }
    private String click(Fields f,String key,int pages) {
        String action=f.or(key,null);
        if (action==null || program.groups().containsKey(action) ||
                pages>1 && Set.of("@next","@prev").contains(action)) return action;
        throw f.bad("未知动作或缺少分页 "+action);
    }
    Label label(Fields f,HubPlan.Point pos,Set<String> npcs) {
        boolean personal=f.flag("personal");
        long interval=period(f,"refresh",1000);
        var pages=new ArrayList<List<Line>>();
        if (f.has("pages")) for (Object raw:f.list("pages")) {
            if (pages.size()>=16) throw f.bad("最多 16 页");
            var page=new Fields(raw,"hologram/page");
            pages.add(lines(page,interval,false,personal));
            page.done();
        } else pages.add(lines(f,interval,false,personal));
        int height=pages.stream().mapToInt(List::size).max().orElseThrow();
        for (var page:pages) for (int i=0;i<page.size();i++)
            if (i>=pages.getFirst().size() && page.get(i).item()!=null ||
                    i<pages.getFirst().size() && (page.get(i).item()==null)!=(pages.getFirst().get(i).item()==null))
                throw f.bad("各页同一行须使用同一种展示实体");
        String color=f.or("background","#40000000");
        if (!color.matches("#[A-Fa-f0-9]{8}")) throw f.bad("背景颜色格式 #AARRGGBB");
        String facing=f.or("facing","center"),align=f.or("align","center");
        if (!Set.of("center","horizontal","vertical","fixed").contains(facing) ||
                !Set.of("left","center","right").contains(align)) throw f.bad("未知朝向或对齐方式");
        String follow=f.or("follow",null);
        if (follow!=null && !npcs.contains(follow)) throw f.bad("未知跟随目标 "+follow);
        var label=new Label(pos,List.copyOf(pages),height,personal,guard(f),
                decimal(f,"distance",1,128,64),decimal(f,"spacing",0.1,3,0.29),decimal(f,"scale",0.1,5,1),
                integer(f,"opacity",0,255,255),Integer.parseUnsignedInt(color.substring(1),16),integer(f,"width",1,2048,200),
                f.flag("shadow"),f.flag("see-through"),facing,align,period(f,"rotate",0),
                click(f,"left",pages.size()),click(f,"right",pages.size()),period(f,"cooldown",300),follow);
        f.done();
        return label;
    }
}
