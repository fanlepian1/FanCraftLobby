package cn.fancraft.lobby.engine;

import cn.fancraft.lobby.api.StoredValue;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static cn.fancraft.lobby.engine.Program.*;

/** 从受信任配置构造完整快照。外部值没有机会被再次当成配置解析。 */
public final class PlanLoader {
    public interface Registry {
        int stackLimit(String material);
        boolean sound(String id);
        default boolean particle(String id) { return false; }
    }
    private final Registry registry;
    private final Map<String,Object> actions=new LinkedHashMap<>(),rules=new LinkedHashMap<>(),templates=new LinkedHashMap<>();
    private final Map<String,Object> formulas=new LinkedHashMap<>();
    private final Map<String,Set<String>> links=new LinkedHashMap<>();
    private final Set<String> warpTargets=new HashSet<>();
    private final Set<String> noticeTargets=new HashSet<>();
    private final Set<String> menuTargets=new HashSet<>();
    private final Conditions conditions=new Conditions(rules,templates.keySet());
    private ZoneId zone=ZoneId.systemDefault();
    private String current;

    private PlanLoader(Registry registry) { this.registry=registry; }

    public static Program read(Path folder,Registry registry) throws IOException {
        var loader=new PlanLoader(registry);
        Path main=folder.resolve("engine.yml");
        if (!Files.isRegularFile(main,LinkOption.NOFOLLOW_LINKS)) throw new IOException("缺少 "+main);
        try (var stream=Files.walk(folder,5)) {
            var files=stream.filter(p -> Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))
                    .filter(p -> p.getFileName().toString().matches("[a-zA-Z0-9_-]+\\.ya?ml")).sorted().limit(65).toList();
            if (files.size()>64) throw new IOException("共享配置文件超过 64 份");
            for (Path path:files) {
                if (Files.size(path)>131072) throw new IOException(path+" 超过 128 KiB");
                loader.add(Files.readString(path),folder.relativize(path).toString(),path.equals(main));
            }
        }
        return loader.build();
    }

    public static Program read(Map<String,String> files,Registry registry) {
        var loader=new PlanLoader(registry);
        if (!files.containsKey("modules/shared/engine.yml")) throw new IllegalArgumentException("缺少 engine.yml");
        files.entrySet().stream().filter(e->e.getKey().startsWith("modules/shared/"))
                .sorted(Map.Entry.comparingByKey()).forEach(e ->
                    loader.add(e.getValue(),e.getKey(),e.getKey().equals("modules/shared/engine.yml")));
        return loader.build();
    }

    public static Program parse(String yaml,Registry registry) {
        var loader=new PlanLoader(registry);
        loader.add(yaml,"engine.yml",true);
        return loader.build();
    }

    private void add(String source,String path,boolean main) {
        var opts=new LoaderOptions();
        opts.setAllowDuplicateKeys(false);
        opts.setMaxAliasesForCollections(0);
        opts.setNestingDepthLimit(64);
        opts.setCodePointLimit(131072);
        Object data;
        try { data=new Yaml(new SafeConstructor(opts)).load(source); }
        catch (RuntimeException ex) { throw new IllegalArgumentException(path+" YAML 解析失败"); }
        var node=new Fields(data,path);
        if (!Integer.valueOf(1).equals(node.take("config-version"))) throw node.bad("版本应为 1");
        if (main && node.has("timezone")) zone=ZoneId.of(node.string("timezone"));
        if (node.has("derived")) new Fields(node.take("derived"),"derived").all().forEach((key,value)->{
            if (formulas.putIfAbsent(StoredValue.key(key),value)!=null || formulas.size()>128)
                throw node.bad("派生变量重复或超过 128 项 "+key);
        });
        merge(node,"actions",actions,"action");
        merge(node,"conditions",rules,"condition");
        merge(node,"items",templates,"item");
        node.done();
    }

    private void merge(Fields node,String key,Map<String,Object> dest,String kind) {
        if (!node.has(key)) return;
        new Fields(node.take(key),key).all().forEach((id,value) -> {
            if (!id.matches("fcl:"+kind+"/[a-z][a-z0-9_/-]{0,63}") || dest.putIfAbsent(id,value)!=null)
                throw node.bad("非法或重复 ID "+id);
        });
        if (dest.size()>256) throw node.bad("资源超过 256 个 "+key);
    }

    private Program build() {
        var derived=new HashMap<String,Value>();
        var edges=new HashMap<String,Set<String>>();
        formulas.forEach((key,value)->{
            Set<String> references=new LinkedHashSet<>();
            edges.put(key,references);
            // Compile with a fresh rule cache so dependencies inside shared rules are captured.
            var compiler=new Conditions(rules,templates.keySet());
            var compiled=ScopedValue.where(Template.FORMULAS,(java.util.function.Consumer<String>)name->{
                reference(name,formulas);
                references.add(name);
            }).call(()->Values.compile(value,compiler,0));
            derived.put(key,compiled);
        });
        var checked=new HashMap<String,Integer>();
        for (var key:edges.keySet()) formulaDepth(key,edges,new LinkedHashSet<>(),checked);
        return ScopedValue.where(Template.FORMULAS,(java.util.function.Consumer<String>)name->reference(name,formulas))
                .call(()->build(derived));
    }
    private int formulaDepth(String id,Map<String,Set<String>> edges,Set<String> path,Map<String,Integer> checked) {
        if (checked.containsKey(id)) return checked.get(id);
        if (!path.add(id) || path.size()>16) throw new IllegalArgumentException("派生变量循环或过深 "+path);
        int depth=1;
        for (var child:edges.get(id)) depth=Math.max(depth,1+formulaDepth(child,edges,path,checked));
        if (depth>16) throw new IllegalArgumentException("派生变量超过 16 层 "+id);
        path.remove(id);
        checked.put(id,depth);
        return depth;
    }
    private Program build(Map<String,Value> derived) {
        var groups=new HashMap<String,Group>();
        var items=new HashMap<String,Item>();
        for (String id:rules.keySet()) conditions.compile(id,0);
        for (String id:templates.keySet()) {
            try { items.put(id,item(id)); }
            catch (RuntimeException ex) { throw new IllegalArgumentException(id+" / "+ex.getMessage(),ex); }
        }
        actions.forEach((id,value) -> {
            current=id;
            links.put(id,new LinkedHashSet<>());
            String permission=null;
            Rule guard=null;
            Object list=value;
            if (value instanceof Map<?,?>) {
                var f=new Fields(value,id);
                if (f.has("permission")) permission=f.node();
                if (f.has("condition")) guard=conditions.compile(f.take("condition"),0);
                list=f.take("steps");
                f.done();
            }
            groups.put(id,new Group(permission,guard,steps(list,1)));
        });
        var heights=new HashMap<String,Integer>();
        for (var id:actions.keySet()) height(id,new LinkedHashSet<>(),heights);
        return new Program(groups,items,zone,menuTargets,noticeTargets,warpTargets,rules,derived);
    }

    private int height(String id,Set<String> path,Map<String,Integer> cache) {
        if (cache.containsKey(id)) return cache.get(id);
        if (!path.add(id)) throw new IllegalArgumentException("动作引用循环 "+path+" -> "+id);
        if (path.size()>8) throw new IllegalArgumentException("动作组超过 8 层 "+path);
        int depth=1;
        for (String child:links.get(id)) depth=Math.max(depth,1+height(child,path,cache));
        if (depth>8) throw new IllegalArgumentException("动作组超过 8 层 "+id);
        path.remove(id);
        cache.put(id,depth);
        return depth;
    }

    private String reference(String id,Map<String,Object> values) {
        if (!values.containsKey(id)) throw new IllegalArgumentException("未定义引用 "+id);
        return id;
    }

    private Map<String,Object> inherited(String id,Set<String> path) {
        if (!path.add(id) || path.size()>16) throw new IllegalArgumentException("物品继承过深或循环 "+path);
        var node=new Fields(templates.get(reference(id,templates)),id);
        var merged=new HashMap<String,Object>();
        if (node.has("extends")) merged.putAll(inherited(node.string("extends"),path));
        merged.putAll(node.all());
        return merged;
    }

    private Item item(String id) {
        var f=new Fields(inherited(id,new LinkedHashSet<>()),id);
        String material=f.string("material").toLowerCase(Locale.ROOT);
        int max=registry.stackLimit(material);
        if (max<=0 || max>99) throw f.bad("材质无效 "+material);
        String amount=f.has("amount")?f.take("amount").toString():"1";
        if (amount.matches("%[^%]+%")) Template.validate(amount.substring(1,amount.length()-1));
        else if (!amount.matches("[1-9][0-9]{0,8}")) throw f.bad("数量应为正整数或单个占位符");
        Template name=f.has("name")?new Template(f.string("name")):null;
        List<Template> lore=new ArrayList<>();
        if (f.has("lore")) for (Object line:f.list("lore")) {
            if (!(line instanceof String s) || lore.size()>=32) throw f.bad("Lore 最多 32 行文本");
            lore.add(new Template(s));
        }
        String use=f.has("use")?reference(f.string("use"),actions):null;
        String left=f.has("left")?reference(f.string("left"),actions):null;
        String shiftLeft=f.has("shift-left")?reference(f.string("shift-left"),actions):null;
        String shiftRight=f.has("shift-right")?reference(f.string("shift-right"),actions):null;
        String model=f.or("item-model",null);
        if (model!=null && !model.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw f.bad("非法物品模型");
        Integer data=null;
        if (f.has("model-data")) {
            if (!(f.take("model-data") instanceof Integer n) || n<0 || n>16_777_216) throw f.bad("无效模型数据");
            data=n;
        }
        var item=new Item(id,material,max,amount,name,lore,f.flag("glow"),model,data,use,left,shiftLeft,shiftRight,
                ItemStyle.parse(f,material,f.has("on-held")?reference(f.string("on-held"),actions):null));
        f.done();
        return item;
    }

    private List<Step> steps(Object source,int depth) {
        if (depth>16 || !(source instanceof List<?> list) || list.isEmpty() || list.size()>128)
            throw new IllegalArgumentException(current+" 动作列表须有 1～128 项且深度不超过 16");
        List<Step> result=new ArrayList<>();
        for (Object raw:list) {
            try { result.add(step(raw,depth)); }
            catch (RuntimeException ex) {
                throw new IllegalArgumentException(current+" ["+result.size()+"] "+ex.getMessage(),ex);
            }
        }
        return List.copyOf(result);
    }

    private Step step(Object raw,int depth) {
        if (raw instanceof String shortForm) {
            String[] parts=shortForm.split(":",2);
            String key=switch (parts[0]) {
                case "message","actionbar","title","subtitle","broadcast","bossbar" -> "text";
                case "particle" -> "particle";
                case "delay" -> "duration";
                case "call" -> "group";
                case "player-command","console-command","proxy-command" -> "command";
                case "connect" -> "server";
                case "warp" -> "id";
                case "open-menu" -> "menu";
                case "give","remove" -> "item";
                case "sound" -> "sound";
                case "link" -> "url";
                default -> "argument";
            };
            raw=parts.length==1?Map.of("type",parts[0]):Map.of("type",parts[0],key,parts[1]);
        }
        var f=new Fields(raw,current);
        String type=f.string("type");
        String permission=f.has("permission")?f.node():null;
        Step step=switch (type) {
            case "message","actionbar","title","subtitle","broadcast" -> {
                Template text=new Template(f.string("text"));
                yield run -> run.deliver(type,null,text);
            }
            case "bossbar" -> {
                Template text=new Template(f.string("text"));
                long millis=f.has("duration")?f.millis("duration"):3000;
                if (millis>60_000) throw f.bad("临时 BossBar 最长 60 秒");
                yield run -> run.deliver(type,String.valueOf(millis),text);
            }
            case "particle" -> {
                String particle=f.string("particle");
                if (!registry.particle(particle)) throw f.bad("需要无额外参数的粒子 "+particle);
                yield run -> run.deliver(type,particle,null);
            }
            case "teleport" -> {
                double x=f.number("x"),y=f.number("y"),z=f.number("z");
                if (Math.abs(x)>29_999_984 || Math.abs(z)>29_999_984 || y< -63 || y>318)
                    throw f.bad("坐标超出世界范围");
                String point=x+","+y+","+z;
                yield run -> run.deliver(type,point,null);
            }
            case "call" -> {
                String id=reference(f.string("group"),actions);
                links.get(current).add(id);
                var argument=f.has("with")?Values.compile(f.take("with"),conditions,0):null;
                yield run -> run.call(id,argument);
            }
            case "delay" -> {
                var delay=f.duration("duration");
                if (delay.amount()>(delay.ticks()?1200:60_000)) throw f.bad("延迟超过 60 秒");
                yield run -> run.delay(delay);
            }
            case "wait-until" -> {
                var rule=conditions.compile(f.take("condition"),0);
                long interval=f.has("interval")?f.millis("interval"):500;
                long duration=f.millis("timeout");
                if (interval<100 || duration>60_000 || duration>interval*100)
                    throw f.bad("等待最多 60 秒、100 轮，间隔至少 100ms");
                var expired=f.has("on-timeout")?steps(f.take("on-timeout"),depth+1):null;
                yield run->run.await(rule,interval,duration,expired);
            }
            case "stop" -> Engine.Run::stop;
            case "require" -> {
                var rule=conditions.compile(f.take("condition"),0);
                yield run->{ if (!Boolean.TRUE.equals(rule.test(run))) run.deny(); };
            }
            case "repeat" -> {
                if (!(f.take("times") instanceof Integer count) || count<1 || count>32) throw f.bad("重复次数 1～32");
                var body=steps(f.take("steps"),depth+1);
                yield run->run.repeat(count,body);
            }
            case "condition" -> {
                Rule condition=conditions.compile(f.take("condition"),0);
                List<Step> yes=steps(f.take("then"),depth+1);
                List<Step> no=f.has("else")?steps(f.take("else"),depth+1):List.of();
                yield run -> run.branch(condition,yes,no);
            }
            case "random" -> {
                var choices=f.list("choices").stream().map(v -> steps(v,depth+1)).toList();
                if (!f.has("weights")) yield run -> run.prepend(choices.get(ThreadLocalRandom.current().nextInt(choices.size())));
                var weights=f.list("weights");
                if (weights.size()!=choices.size()) throw f.bad("权重与选项数不符");
                int[] sums=new int[choices.size()];
                for (int i=0;i<sums.length;i++) {
                    if (!(weights.get(i) instanceof Integer n) || n<1 || n>1_000_000) throw f.bad("权重须为 1～1000000");
                    sums[i]=(i==0?0:sums[i-1])+n;
                }
                yield run->{
                    int n=ThreadLocalRandom.current().nextInt(sums[sums.length-1]);
                    int i=0;
                    while (n>=sums[i]) i++;
                    run.prepend(choices.get(i));
                };
            }
            case "set","add","subtract","toggle","append","discard","expire","persist","delete" -> {
                var key=Variables.Key.parse(f.string("key"));
                boolean operand=Set.of("set","add","subtract","append","discard").contains(type);
                Object rawValue=operand?f.take("value"):null;
                if ((type.equals("add") || type.equals("subtract")) &&
                        !(rawValue instanceof Number || rawValue instanceof Map<?,?>)) throw f.bad("增减需要数值");
                if ((type.equals("append") || type.equals("discard")) && rawValue instanceof List<?>) throw f.bad("需要标量");
                var value=operand?Values.compile(rawValue,conditions,0):null;
                long ttl=type.equals("expire") || !Set.of("persist","delete").contains(type) && f.has("ttl")?f.millis("ttl"):0;
                yield run -> run.write(key,type,value,ttl);
            }
            case "extension" -> {
                String provider=f.string("provider"),name=StoredValue.key(f.string("name"));
                var value=Values.compile(f.has("input")?f.take("input"):"",conditions,0);
                yield run->run.extensionAction(provider,name,value.get(run));
            }
            case "player-command","console-command","proxy-command" -> {
                String command=f.string("command");
                boolean valid=switch (type) {
                    case "player-command" -> Set.of("menu","spawn","hide","show","visibility").contains(command);
                    case "console-command" -> command.equals("fcl diagnostics");
                    default -> command.matches("server [a-z][a-z0-9_-]{0,31}");
                };
                if (!valid) throw f.bad("命令未授权 "+type);
                String node="fcl.action."+type;
                yield run->{
                    if (!run.authorized(node)) run.deny();
                    else run.deliver(type,command,null);
                };
            }
            case "cooldown" -> {
                String key=StoredValue.key(f.string("key"));
                long duration=f.millis("duration");
                yield run -> run.cooldown(key,duration);
            }
            case "count" -> Engine.Run::count;
            case "give","remove" -> {
                String item=reference(f.string("item"),templates);
                yield run -> run.deliver(type,item,null);
            }
            case "sound" -> {
                String sound=f.string("sound");
                if (sound.equals("UI_BUTTON_CLICK")) sound="ui.button.click";
                String id=sound;
                if (!registry.sound(id)) throw f.bad("未知音效 "+id);
                yield run -> run.deliver(type,id,null);
            }
            case "link" -> {
                String url=f.string("url");
                var uri=URI.create(url);
                if (!"https".equals(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null)
                    throw f.bad("需要静态 HTTPS 地址");
                yield run -> run.deliver(type,url,null);
            }
            case "open-menu","connect" -> {
                String target=f.string(type.equals("connect")?"server":"menu");
                if (!target.matches("[a-z][a-z0-9_:/-]{0,63}")) throw f.bad("无效目标");
                if (type.equals("open-menu")) menuTargets.add(target);
                yield run -> run.deliver(type,target,null);
            }
            case "warp" -> {
                String id=f.string("id");
                warpTargets.add(id);
                yield run->run.deliver(type,id,null);
            }
            case "notice" -> {
                String key=f.string("id");
                noticeTargets.add(key);
                yield run -> run.deliver(type,key,null);
            }
            case "preference" -> {
                String key=f.string("key"),value=f.or("value","toggle");
                if (!Set.of("private","mentions","global","sidebar","chat","announcements","sounds","particles","holograms","welcome","badge","visibility").contains(key)
                        || !(key.equals("badge")?value.matches("[a-z][a-z0-9_-]{0,23}"):
                        key.equals("visibility")?Set.of("all","admins","hidden","toggle").contains(value):
                        Set.of("on","off","toggle").contains(value))) throw f.bad("无效玩家偏好");
                yield run->run.deliver(type,key+" "+value,null);
            }
            case "close-menu","spawn","visibility","menu-back" -> run -> run.deliver(type,null,null);
            default -> throw f.bad("未知或未授权动作 "+type);
        };
        boolean effect=Set.of("warp","notice","preference","give","remove","connect","open-menu","teleport","spawn","menu-back","visibility",
                "extension","player-command","console-command","proxy-command","broadcast").contains(type);
        var yes=effect && f.has("on-success")?steps(f.take("on-success"),depth+1):null;
        var no=effect && f.has("on-rejected")?steps(f.take("on-rejected"),depth+1):null;
        f.done();
        return run -> {
            if (permission!=null && !run.authorized(permission)) run.deny();
            else if (yes!=null || no!=null) run.effect(step,yes,no);
            else step.run(run);
        };
    }
}
