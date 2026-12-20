package cn.fancraft.lobby.services;

import cn.fancraft.lobby.api.PermissionProvider;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.MarkedYAMLException;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** 先完整解析和交叉校验，再一次性发布不可变快照。 */
public record Settings(Boot boot, Permissions permissions, Messages messages, String level,int commandCooldown) {
    public record Boot(String id, int capacity, int port, String secretEnv, int view, int entityView,
                       Set<String> disabled, int failureLimit, int queue, int checkpoint, int shutdown,Set<String> extensions) {
        public Boot { disabled=Set.copyOf(disabled); extensions=Set.copyOf(extensions); }
    }
    public record Messages(String welcome, String denied, String maintenance) {}
    public record Permissions(Set<UUID> admins, Set<String> defaults,PlayerPolicy policy) implements PermissionProvider {
        public Permissions {
            admins=Set.copyOf(admins);
            defaults=Set.copyOf(defaults);
        }
        public PlayerPolicy.Access access(UUID id,boolean local,Set<String> proxy) {
            return policy.resolve(id,local,proxy,defaults,admins.contains(id));
        }
        @Override public boolean allowed(UUID id, String node) {
            return access(id,false,Set.of()).allowed(node);
        }
    }

    private static final List<String> OPTIONAL=List.of("welcome","monitor","status");
    private static final List<String> FILES=List.of("config","modules","permissions","network",
            "storage","messages","security","performance","logger");

    private static String name(String id) {
        return (id.equals("config")?"":"configs/")+id+".yml";
    }

    public static void initialize(Path root) throws IOException {
        for (String dir:List.of("configs","modules","extensions","worlds","data","cache","logs"))
            Files.createDirectories(root.resolve(dir));
        for (String id:FILES) {
            String file=name(id);
            Path dest=root.resolve(file);
            if (Files.exists(dest)) continue;
            try (var in=Settings.class.getResourceAsStream("/defaults/"+file)) {
                Files.copy(Objects.requireNonNull(in,file),dest);
            }
        }
    }

    public static List<String> files() { return FILES.stream().map(Settings::name).toList(); }
    public static Settings read(Path dir) throws IOException {
        var data=new HashMap<String,String>();
        for (String name:files()) {
            Path path=dir.resolve(name);
            if (Files.size(path)>131072) throw new IOException(name+" 超过 128 KiB");
            data.put(name,Files.readString(path));
        }
        return read(data);
    }
    public static Settings read(Map<String,String> root) {
        var main=read(root,"config","server-id","max-players");
        var modules=read(root,"modules","welcome","monitor","status","failure-limit");
        var net=read(root,"network","port");
        var security=read(root,"security","secret-env","trusted-extensions","command-cooldown-ms");
        boolean legacy=security.number("config-version",1,2)==1;
        if (legacy && (security.values.containsKey("trusted-extensions") || security.values.containsKey("command-cooldown-ms")))
            throw security.invalid("config-version","新字段要求版本 2");
        Set<String> extensions=legacy?Set.of():security.strings("trusted-extensions");
        if (extensions.size()>16 || extensions.stream().anyMatch(n->!n.matches("[A-Za-z][A-Za-z0-9_-]{0,39}") ||
                n.toLowerCase(Locale.ROOT).startsWith("fcl-")) ||
                extensions.stream().map(n->n.toLowerCase(Locale.ROOT)).distinct().count()!=extensions.size())
            throw security.invalid("trusted-extensions","最多 16 个不重复的扩展名称，保留 FCL- 前缀");
        var storage=read(root,"storage","queue-size","checkpoint-seconds","shutdown-seconds");
        var perf=read(root,"performance","chunk-view-distance","entity-view-distance");
        var roles=read(root,"permissions","administrators","default-permissions","groups","default-groups","members","titles");
        var messages=read(root,"messages","welcome","denied","maintenance");
        var log=read(root,"logger","level");
        var disabled=new HashSet<String>();
        for (String id:OPTIONAL) if (!modules.value(id,Boolean.class)) disabled.add(id);
        var boot=new Boot(main.string("server-id","[a-z][a-z0-9-]{0,31}"),main.number("max-players",1,50),
                net.number("port",1024,65535),security.string("secret-env","[A-Z][A-Z0-9_]{0,63}"),
                perf.number("chunk-view-distance",2,10),perf.number("entity-view-distance",1,10),
                disabled,modules.number("failure-limit",1,100),storage.number("queue-size",128,8192),
                storage.number("checkpoint-seconds",5,600),storage.number("shutdown-seconds",5,120),extensions);
        var admins=new HashSet<UUID>();
        for (String id:roles.strings("administrators")) {
            try {
                UUID uuid=UUID.fromString(id);
                if (!uuid.toString().equalsIgnoreCase(id)) throw new IllegalArgumentException();
                admins.add(uuid);
            } catch (IllegalArgumentException ex) { throw roles.invalid("administrators","标准 UUID 列表"); }
        }
        var nodes=roles.strings("default-permissions");
        for (String node:nodes) if (!node.matches("[a-z][a-z0-9.-]{0,95}"))
            throw roles.invalid("default-permissions","精确权限节点");
        return new Settings(boot,new Permissions(admins,nodes,PlayerPolicy.read(roles.values)),
                new Messages(messages.text("welcome"),messages.text("denied"),messages.text("maintenance")),
                log.string("level","TRACE|DEBUG|INFO|WARN|ERROR"),legacy?150:security.number("command-cooldown-ms",0,60000));
    }

    private static Section read(Map<String,String> root,String id,String... keys) {
        String file=name(id);
        String source=root.get(file);
        if (source==null) throw new IllegalArgumentException("缺少 "+file);
        if (source.length()>131072) throw new IllegalArgumentException(file+" 超过 128 KiB");
        var options=new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setNestingDepthLimit(8);
        Object parsed;
        try {
            parsed=new Yaml(new SafeConstructor(options)).load(source);
        } catch (MarkedYAMLException ex) {
            var mark=ex.getProblemMark();
            throw new IllegalArgumentException(file+" YAML 格式错误"+(mark==null?"":"，行 "+(mark.getLine()+1)));
        } catch (RuntimeException ex) { throw new IllegalArgumentException(file+" YAML 解析失败"); }
        if (!(parsed instanceof Map<?,?> map)) throw new IllegalArgumentException(file+" 需要键值表");
        var section=new Section(file,map);
        section.number("config-version",1,id.equals("security")?2:1);
        for (Object key:map.keySet()) if (!(key instanceof String) || (!key.equals("config-version") && !List.of(keys).contains(key)))
            throw new IllegalArgumentException(file+" 未知字段");
        return section;
    }

    private record Section(String path,Map<?,?> values) {
        IllegalArgumentException invalid(String key,String expected) {
            return new IllegalArgumentException(path+" / "+key+" 应为 "+expected);
        }
        <T> T value(String key,Class<T> type) {
            var v=values.get(key);
            if (!type.isInstance(v)) throw invalid(key,type.getSimpleName());
            return type.cast(v);
        }
        String text(String key) { return string(key,".{1,256}"); }
        String string(String key,String regex) {
            String s=value(key,String.class);
            if (!Pattern.matches(regex,s)) throw invalid(key,regex);
            return s;
        }
        int number(String key,int min,int max) {
            int n=value(key,Integer.class);
            if (n<min || n>max) throw invalid(key,min+"～"+max);
            return n;
        }
        Set<String> strings(String key) {
            var result=new HashSet<String>();
            if (!(values.get(key) instanceof List<?> list)) throw invalid(key,"列表");
            for (Object o:list) {
                if (!(o instanceof String s) || !result.add(s)) throw invalid(key,"不重复的字符串列表");
            }
            return result;
        }
    }
}
