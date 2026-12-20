package cn.fancraft.lobby.engine;

import java.util.*;
import static cn.fancraft.lobby.engine.HubPlan.*;

final class MenuCompiler {
    private static final List<String> CLICKS=List.of("click","left","right","shift-left","shift-right","middle",
            "number-1","number-2","number-3","number-4","number-5","number-6","number-7","number-8","number-9",
            "drop","control-drop","offhand","double");
    private final Program program;
    private final Conditions conditions;
    private final Map<String,Object> templates;
    private final Map<String,Icon> components=new HashMap<>();

    MenuCompiler(Fields menu,Program program) {
        this.program=program;
        conditions=new Conditions(program.conditions(),program.items().keySet());
        templates=section(menu,"templates");
        templates.forEach(this::checkTemplate);
        section(menu,"components").forEach((key,value)->components.put(key,parse(value,key,true,false)));
    }
    private static Map<String,Object> section(Fields f,String name) {
        if (!f.has(name)) return Map.of();
        var map=new Fields(f.take(name),name).all();
        if (map.size()>128) throw f.bad(name+" 超出 128 项");
        return map;
    }
    private void checkTemplate(String key,Object value) { resolve(value,key); }
    Map<String,Object> resolve(Object raw,String id) {
        var chain=new ArrayDeque<Map<String,Object>>();
        var seen=new HashSet<String>();
        while (true) {
            var f=new Fields(raw,id);
            String parent=f.or("extends",null);
            chain.push(f.all());
            if (parent==null) break;
            raw=templates.get(parent);
            if (raw==null || !seen.add(parent) || seen.size()>16) throw f.bad("模板缺失、循环或过深 "+parent);
        }
        var out=new HashMap<String,Object>();
        while (!chain.isEmpty()) chain.pop().forEach((key,value)->{
            if (out.containsKey(key) && Set.of("icons","slots").contains(key)) {
                var merged=new HashMap<>(new Fields(out.get(key),key).all());
                merged.putAll(new Fields(value,key).all());
                out.put(key,merged);
            } else out.put(key,value);
        });
        return out;
    }
    Guard guard(Fields f) {
        if (!f.has("condition")) return null;
        var raw=f.take("condition");
        return new Guard(raw,conditions.compile(raw,0));
    }
    private String group(Fields f,String key) {
        String id=f.string(key);
        if (!program.groups().containsKey(id)) throw f.bad("未知动作 "+id);
        return id;
    }
    private Map<String,Binding> bindings(Fields f,List<String> keys,boolean navigation) {
        var result=new HashMap<String,Binding>();
        for (String key:keys) if (f.has(key)) {
            Object raw=f.take(key);
            var b=new Fields(raw instanceof String?Map.of("action",raw):raw,key);
            String action=b.string("action");
            if (!program.groups().containsKey(action) && !(navigation &&
                    action.matches("@(next|prev|root|clear|page-[1-9][0-9]{0,2})"))) throw f.bad("未知动作 "+action);
            result.put(key,new Binding(action,guard(b),b.has("cooldown")?b.millis("cooldown"):0));
            b.done();
        }
        return Map.copyOf(result);
    }
    Map<String,Binding> events(Fields f) {
        return bindings(f,List.of("on-open","on-close","on-tick","on-page","outside"),false);
    }
    Icon icon(Object raw,String id) {
        if (raw instanceof String name) {
            var icon=components.get(name);
            if (icon==null) throw new IllegalArgumentException(id+" 未知组件 "+name);
            return icon;
        }
        return parse(raw,id,true,false);
    }
    Map<Integer,Icon> bar(Fields hot) {
        var bar=new HashMap<Integer,Icon>();
        for (var entry:new Fields(hot.take("slots"),"hotbar").all().entrySet()) {
            String slot=entry.getKey();
            if (!slot.matches("[1-9]|offhand")) throw hot.bad("槽位使用带引号的 1～9 或 offhand");
            Object raw=entry.getValue();
            if (raw instanceof String value) raw=Map.of("item",value);
            bar.put(slot.equals("offhand")?45:Integer.parseInt(slot)-1,parse(raw,slot,true,true));
        }
        return Map.copyOf(bar);
    }
    private String item(Fields f,Object value) {
        if (!(value instanceof String id) || !program.items().containsKey(id)) throw f.bad("未知物品 "+value);
        return id;
    }
    private Icon parse(Object raw,String id,boolean root,boolean bar) {
        var f=new Fields(raw,id+"/icon");
        String item=item(f,f.take("item"));
        var states=new ArrayList<Icon>();
        if (root && f.has("states")) for (Object state:f.list("states")) {
            var child=parse(state,id,false,bar);
            if (child.guard()==null) throw f.bad("状态必须指定 condition");
            states.add(child);
        }
        var frames=new ArrayList<String>();
        frames.add(item);
        if (f.has("frames")) for (Object frame:f.list("frames")) frames.add(item(f,frame));
        long interval=f.has("refresh")?f.millis("refresh"):frames.size()>1?1000:0;
        if (interval!=0 && interval<100) throw f.bad("刷新周期至少 100ms");
        if (f.has("provider") && frames.size()<2) throw f.bad("物品提供器需要 frames");
        var result=new Icon(item,bar?Map.of():bindings(f,CLICKS,true),guard(f),List.copyOf(states),
                List.copyOf(frames),interval,f.or("keywords",item),f.or("provider",null));
        f.done();
        return result;
    }
    Pages pages(Fields parent,int size,Map<Integer,Icon> fixed) {
        if (!parent.has("pages")) return null;
        var f=new Fields(parent.take("pages"),"pages");
        var slots=new ArrayList<Integer>();
        for (Object slot:f.list("slots")) {
            if (!(slot instanceof Integer i) || i<0 || i>=size || fixed.containsKey(i) || slots.contains(i))
                throw f.bad("分页槽位越界或重复 "+slot);
            slots.add(i);
        }
        var entries=new ArrayList<Icon>();
        for (Object value:f.list("entries")) entries.add(icon(value,"pages"));
        if (f.flag("sort")) entries.sort(Comparator.comparing(Icon::keywords,String.CASE_INSENSITIVE_ORDER));
        var pages=new Pages(List.copyOf(slots),List.copyOf(entries),f.has("empty")?icon(f.take("empty"),"empty"):null,
                f.flag("remember"),f.or("provider",null));
        f.done();
        return pages;
    }
    Form form(Fields f,String type) {
        if (!Set.of("anvil","sign","book","dialog").contains(type)) return null;
        String search=f.or("search",null);
        String submit=search==null?group(f,"submit"):null;
        int max=type.equals("anvil")?50:256;
        if (f.has("limit")) {
            if (!(f.take("limit") instanceof Integer n) || n<1 || n>max) throw f.bad("输入长度上限 "+max);
            max=n;
        }
        String format=f.or("format","text");
        if (!Set.of("text","integer","username").contains(format)) throw f.bad("未知输入格式");
        return new Form(submit,max,format,type.equals("dialog")?f.string("fallback"):null,search);
    }
}
