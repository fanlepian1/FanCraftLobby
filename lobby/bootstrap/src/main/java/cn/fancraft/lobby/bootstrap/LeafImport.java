package cn.fancraft.lobby.bootstrap;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import org.yaml.snakeyaml.Yaml;

/** Read-only allowlisted Leaf plugin inventory. Output consists only of opt-in fragments. */
final class LeafImport {
    private static final List<String> PLUGINS=List.of("SuperLobbyDeluxe","Essentials","ZNPCsPlus","TrMenu",
            "SimpleJumpPads","TimeSyncPlugin","GSit","LuckPerms","IP2Region","FastAsyncWorldEdit");
    private final List<String> report=new ArrayList<>();
    private final Map<String,Map<String,Object>> fragments=new TreeMap<>();
    private int converted,skipped;
    static String run(Path root,Path plugins) throws IOException {
        if (Files.isSymbolicLink(plugins) || !Files.isDirectory(plugins,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("请输入 Leaf 的 plugins 副本目录");
        var importer=new LeafImport();
        var source=plugins.toRealPath();
        var target=ConfigFiles.path(root,"data/imports/leaf-"+UUID.randomUUID());
        if (target.startsWith(source)) throw new IOException("导入输出不能位于源目录中");
        for (String name:PLUGINS) {
            Path dir=ConfigFiles.path(source,name);
            if (!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS)) continue;
            importer.report.add("- "+name+" 已发现");
            switch (name) {
                case "SuperLobbyDeluxe" -> importer.read(dir,"config.yml","spawn");
                case "Essentials" -> importer.read(dir,"spawn.yml","essentials");
                case "ZNPCsPlus" -> importer.folder(dir,"npcs","npc");
                case "TrMenu" -> importer.folder(dir,"menus","menu");
                case "SimpleJumpPads" -> importer.read(dir,"config.yml","pads");
                case "TimeSyncPlugin" -> importer.read(dir,"config.yml","time");
                default -> importer.report.add("  - 请手动配置，未读取插件数据");
            }
        }
        Files.createDirectories(target);
        for (var item:importer.fragments.entrySet())
            Files.writeString(target.resolve(item.getKey()+".yml"),new Yaml().dumpAsMap(item.getValue()),StandardOpenOption.CREATE_NEW);
        String counts="converted="+importer.converted+" skipped="+importer.skipped;
        Files.writeString(target.resolve("README.md"),"# Leaf 迁移草稿\n\n"+counts+
                "\n\n以下是候选字段。请核对世界、坐标、物品和时区，逐项合并到对应模块后运行 --check 和 --world-check。"+
                "菜单只保留布局与基础物品，NPC 仅提取位置。没有迁移命令、动作、玩家数据或权限。\n\n"+
                String.join("\n",importer.report)+"\n",StandardOpenOption.CREATE_NEW);
        return root.relativize(target)+" "+counts;
    }
    private void folder(Path dir,String name,String type) throws IOException {
        var folder=ConfigFiles.path(dir,name);
        if (!Files.isDirectory(folder,LinkOption.NOFOLLOW_LINKS)) { skipped++;report.add("  - 找不到 "+name+"/");return; }
        try (Stream<Path> list=Files.list(folder)) {
            var paths=list.limit(257).toList();
            if (paths.size()>256) throw new IOException("源目录条目超过 256，请分批迁移");
            for (var p:paths.stream().sorted().toList()) {
                String file=p.getFileName().toString();
                if (file.matches("[A-Za-z0-9_-]{1,32}\\.ya?ml")) read(folder,file,type);
                else skipped++;
            }
        }
    }
    private static Object get(Map<?,?> map,String key) {
        for (var e:map.entrySet()) if (key.equalsIgnoreCase(String.valueOf(e.getKey()))) return e.getValue();
        return null;
    }
    private static Map<?,?> map(Object raw) {
        if (raw instanceof Map<?,?> m) return m;
        throw new IllegalArgumentException();
    }
    private static double number(Object raw) {
        if (raw instanceof Number n && Double.isFinite(n.doubleValue()) && Math.abs(n.doubleValue())<=30000000)
            return n.doubleValue();
        throw new IllegalArgumentException();
    }
    private static List<Double> point(Object value) {
        var m=map(value);
        return List.of(number(get(m,"x")),number(get(m,"y")),number(get(m,"z")),
                number(Objects.requireNonNullElse(get(m,"yaw"),0)),number(Objects.requireNonNullElse(get(m,"pitch"),0)));
    }
    private Map<String,Object> section(String name) {
        return fragments.computeIfAbsent(name,k->new TreeMap<>());
    }
    private void read(Path dir,String file,String type) throws IOException {
        String id="legacy_"+file.split("[.]")[0].toLowerCase(Locale.ROOT);
        Path path=ConfigFiles.path(dir,file);
        String label=dir.getFileName()+"/"+file;
        try {
            if (!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)) throw new IOException();
            Map<String,Object> data;
            try (var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)) { data=Extensions.yaml(in); }
            switch(type) {
                case "spawn","essentials" -> {
                    var pos=point(type.equals("spawn")?get(data,"spawn"):get(map(get(data,"spawns")),"default"));
                    if (section("world").putIfAbsent("spawn",pos)!=null) throw new IllegalArgumentException();
                }
                case "time" -> {
                    var zone=java.time.ZoneId.of((String)get(data,"timezone"));
                    section("time").putAll(Map.of("mode","real","timezone",zone.getId()));
                }
                case "npc" -> {
                    var position=point(get(data,"location"));
                    if (section("npcs").putIfAbsent("fcl:npc/"+id,
                            Map.of("type","mannequin","position",position,"name",id,"distance",5,"cooldown","350ms"))!=null) throw new IllegalArgumentException();
                }
                case "pads" -> {
                    var list=new ArrayList<Map<String,Object>>();
                    for (Object pad:(List<?>)get(data,"pads")) {
                        if (list.size()>=64) throw new IllegalArgumentException();
                        var xyz=point(pad).subList(0,3);
                        if (xyz.stream().anyMatch(x->x!=Math.rint(x))) throw new IllegalArgumentException();
                        list.add(Map.of("position",xyz.stream().map(Double::intValue).toList()));
                    }
                    if (list.isEmpty()) throw new IllegalArgumentException();
                    section("movement").put("pads",list);
                }
                case "menu" -> menu(data,id);
                default -> throw new IllegalArgumentException();
            }
            report.add("  - "+label+" 已提取 "+type);
            converted++;
        } catch (RuntimeException | IOException bad) {
            report.add("  - "+label+" 已跳过，请检查结构、大小或重复 ID");
            skipped++;
        }
    }
    private void menu(Map<?,?> data,String id) {
        var layout=(List<?>)get(data,"layout");
        if (layout.isEmpty() || layout.size()>6) throw new IllegalArgumentException();
        var icons=map(get(data,"icons"));
        var items=new TreeMap<String,Object>();
        var symbols=new TreeMap<String,Object>();
        for (Object raw:layout) {
            String line=(String)raw;
            if (!line.matches("[ A-Za-z0-9]{9}")) throw new IllegalArgumentException();
            for (char symbol:line.toCharArray()) if (symbol!=' ') {
                String key=String.valueOf(symbol);
                var display=map(get(map(icons.get(key)),"display"));
                String material=((String)get(display,"material")).toUpperCase(Locale.ROOT);
                if (!material.matches("[A-Z][A-Z0-9_]{0,63}")) throw new IllegalArgumentException();
                String item="fcl:item/"+id+"_"+(int)symbol;
                items.put(item,Map.of("material",material,"name",material));
                symbols.put(key,Map.of("item",item));
            }
        }
        if (items.isEmpty() || section("menus").putIfAbsent("fcl:menu/"+id,
                Map.of("title",id,"rows",layout.size(),"layout",layout,"icons",symbols))!=null)
            throw new IllegalArgumentException();
        section("items").putAll(items);
    }
}
