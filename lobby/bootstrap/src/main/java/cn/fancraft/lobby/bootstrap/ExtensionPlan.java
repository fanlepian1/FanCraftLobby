package cn.fancraft.lobby.bootstrap;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

/** Dependency resolution is performed before constructing any extension classes. */
record ExtensionPlan(String name,Path file,String main,Set<String> required,Set<String> optional) {
    static final Map<String,String> OFFICIAL=Map.of("FCL-GSit","cn.fancraft.gsit.GSit",
            "FCL-IP2Region","cn.fancraft.ip2region.IP2Region");
    private static Set<String> dependencies(Map<String,Object> descriptor,String key) {
        if (!(descriptor.getOrDefault(key,List.of()) instanceof List<?> list) || list.size()>18)
            throw new IllegalArgumentException("依赖列表无效");
        var names=new TreeSet<String>();
        for (Object item:list) if (!(item instanceof String n) || !n.matches("[a-zA-Z][a-zA-Z0-9_-]{0,39}") || !names.add(n))
            throw new IllegalArgumentException("依赖项无效");
        return Set.copyOf(names);
    }
    static ExtensionPlan read(Path file,String expected) throws IOException {
        if (Files.isSymbolicLink(file) || !Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) ||
                Files.size(file)>32L*1024*1024) throw new IOException("扩展文件无效");
        try (var jar=new JarFile(file.toFile())) {
            var entry=jar.getJarEntry("fclextension.yml");
            if (entry==null) throw new IOException("缺少 fclextension.yml");
            Map<String,Object> spec;
            try (var in=jar.getInputStream(entry)) { spec=Extensions.yaml(in); }
            if (!expected.equals(spec.get("name")) || !Set.of("0.7","0.17").contains(spec.get("api-version"))
                    || !(spec.get("version") instanceof String version) || !version.matches("[0-9]+[.][0-9]+[.][0-9]+([-+][a-zA-Z0-9.-]+)?")
                    || !(spec.get("main") instanceof String main) || !main.matches("[a-zA-Z_][a-zA-Z0-9_.$]{1,180}")
                    || jar.getJarEntry(main.replace('.','/')+".class")==null
                    || OFFICIAL.containsKey(expected) && (!main.equals(OFFICIAL.get(expected)) || !version.equals("0.17.0")))
                throw new IOException("版本或入口不兼容");
            var hard=dependencies(spec,"dependencies");
            var soft=dependencies(spec,"soft-dependencies");
            if (hard.contains(expected) || soft.contains(expected) || !Collections.disjoint(hard,soft))
                throw new IOException("不能依赖自身或重复声明依赖");
            return new ExtensionPlan(expected,file,main,hard,soft);
        }
    }
    static List<ExtensionPlan> discover(Path dir,Set<String> allowed) throws IOException {
        if (Files.isSymbolicLink(dir)) throw new IOException("扩展目录不允许链接");
        List<Path> jars;
        try (var stream=Files.list(dir)) {
            jars=stream.filter(f->f.getFileName().toString().endsWith(".jar")).limit(129).toList();
        }
        if (jars.size()>128) throw new IOException("扩展目录文件过多");
        var names=new TreeSet<>(OFFICIAL.keySet());
        names.addAll(allowed);
        var candidates=new TreeMap<String,ExtensionPlan>();
        for (String name:names) {
            var pattern=Pattern.compile(Pattern.quote(name)+"(-[0-9]+[.][0-9]+[.][0-9]+)?[.]jar",Pattern.CASE_INSENSITIVE);
            var matches=jars.stream().filter(f->pattern.matcher(f.getFileName().toString()).matches()).toList();
            if (matches.size()!=1) {
                Lobby.CONTROL.info("EXT {} {}，跳过",name,matches.isEmpty()?"未安装":"重复");
                continue;
            }
            try { candidates.put(name,read(matches.getFirst(),name)); }
            catch (IOException | RuntimeException e) { Lobby.CONTROL.warn("EXT {} 描述文件、版本或入口无效",name); }
        }
        var ordered=order(candidates);
        ordered.forEach(item->candidates.remove(item.name()));
        for (String name:candidates.keySet()) Lobby.CONTROL.warn("EXT {} 强依赖缺失或循环",name);
        return ordered;
    }
    static List<ExtensionPlan> order(Map<String,ExtensionPlan> candidates) {
        var sorted=new ArrayList<ExtensionPlan>();
        var done=new HashSet<String>();
        while (true) {
            var next=candidates.values().stream().filter(p->!done.contains(p.name()) && done.containsAll(p.required()))
                    .min(Comparator.<ExtensionPlan,Boolean>comparing(p->p.optional().stream()
                            .anyMatch(n->candidates.containsKey(n) && !done.contains(n))).thenComparing(ExtensionPlan::name));
            if (next.isEmpty()) return List.copyOf(sorted);
            var item=next.get();
            done.add(item.name());
            sorted.add(item);
        }
    }
}
