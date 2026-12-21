package cn.fancraft.velocity;

import com.velocitypowered.api.proxy.ProxyServer;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import static cn.fancraft.protocol.Wire.*;

record Catalog(int port,String lobby,List<String> waiting,int timeout,Map<String,Node> nodes,Set<String> permissionGroups,Set<String> chatServers,List<String> chatFilter,
               int recoveryBatch,Map<String,Routing.Mode> routing) {
    static Catalog load(ProxyServer proxy,Path root) throws IOException {
        Files.createDirectories(root);
        Path file=root.resolve("servers.yml");
        if (Files.notExists(file)) try (var in=Catalog.class.getResourceAsStream("/servers.yml")) {
            Files.copy(Objects.requireNonNull(in),file);
        }
        var options=new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setCodePointLimit(65536);
        Map<String,Object> cfg;
        try (var in=Files.newBufferedReader(file)) { cfg=new Yaml(new SafeConstructor(options)).load(in); }
        fields(cfg,"lobby","port","mode","waiting","wait-seconds","servers","groups","chat-servers","chat-filter",
                "permission-groups","routing","recovery-batch");
        int batch=(int)cfg.getOrDefault("recovery-batch",5);
        if (batch<1 || batch>50) throw new IllegalArgumentException("recovery-batch 越界");
        var routes=new HashMap<String,Routing.Mode>();
        ((Map<?,?>)cfg.getOrDefault("routing",Map.of())).forEach((key,value)->
                routes.put(id((String)key),Routing.Mode.valueOf((String)value)));
        String main=id((String)cfg.get("lobby"));
        var waiting=((List<?>)cfg.getOrDefault("waiting",List.of())).stream().map(x -> id((String)x)).toList();
        if (waiting.contains(main) || waiting.size()>4 || new HashSet<>(waiting).size()!=waiting.size())
            throw new IllegalArgumentException("等待链循环或过长");
        int port=(int)cfg.get("port"), timeout=(int)cfg.getOrDefault("wait-seconds",60);
        if (port<1024 || port>65535 || timeout<5 || timeout>600) throw new IllegalArgumentException("端口或等待时间越界");
        Map<?,?> settings=(Map<?,?>)cfg.getOrDefault("servers",Map.of());
        Map<?,?> groups=(Map<?,?>)cfg.getOrDefault("groups",Map.of());
        groups.forEach((key,value)->field(groups,id((String)key),""));
        var keys=new TreeSet<String>();
        String mode=(String)cfg.getOrDefault("mode","MERGE");
        if (!Set.of("MERGE","DISCOVERY","LOCAL").contains(mode)) throw new IllegalArgumentException("未知发现模式");
        if (!mode.equals("LOCAL")) proxy.getAllServers().forEach(s -> keys.add(id(s.getServerInfo().getName())));
        if (!mode.equals("DISCOVERY")) settings.keySet().forEach(k -> keys.add(id((String)k)));
        if (keys.size()>48 || !keys.contains(main) || !keys.containsAll(waiting)) throw new IllegalArgumentException("目录缺项或超限");
        Map<String,Node> nodes=new LinkedHashMap<>();
        Set<String> secrets=new HashSet<>();
        for (String key:keys) {
            Map<?,?> s=mode.equals("DISCOVERY") || !settings.containsKey(key)?Map.of():(Map<?,?>)settings.get(key);
            fields(s,"name","group","icon","description","order","visible","bridge","permission","maintenance",
                    "weight","limit","protocols","whitelist-permission");
            var protocols=new HashSet<Integer>();
            if (s.containsKey("protocols")) {
                for (var value:(List<?>)s.get("protocols")) if (!protocols.add((Integer)value))
                    throw new IllegalArgumentException("协议号重复 "+key);
                if (protocols.isEmpty()) throw new IllegalArgumentException("协议号为空 "+key);
            }
            var rules=new Routing.Options(s.containsKey("weight")?(int)s.get("weight"):1,
                    s.containsKey("limit")?(int)s.get("limit"):0,protocols,field(s,"whitelist-permission",""));
            String group=id(field(s,"group","default"));
            boolean hub=main.equals(key)||waiting.contains(key);
            var policy=Node.Policy.valueOf(field(s,"bridge",hub?"REQUIRED":"AUTO"));
            if (hub && policy!=Node.Policy.REQUIRED) throw new IllegalArgumentException("大厅必须报告就绪");
            String token=System.getenv("FCL_TOKEN_"+key.toUpperCase(Locale.ROOT).replace('-','_'));
            if (policy==Node.Policy.DISABLED) token=null;
            if (token==null && policy==Node.Policy.REQUIRED || token!=null &&
                    (!token.matches("[a-zA-Z0-9_-]{32,128}") || !secrets.add(token)))
                throw new IllegalArgumentException("节点密钥缺失、重复或无效 "+key);
            var config=new Node.Config(key,field(s,"name",key),group,field(s,"icon","grass_block"),
                    field(s,"description",""),s.containsKey("order")?(int)s.get("order"):0,
                    !hub && (!s.containsKey("visible") || (boolean)s.get("visible")),field(s,"permission",""),
                    field(groups,group,""),policy,s.containsKey("maintenance") && (boolean)s.get("maintenance"));
            nodes.put(key,new Node(config,hub?"lobby":"bridge",token,rules));
        }
        var roles=new HashSet<String>();
        for (Object value:(List<?>)cfg.getOrDefault("permission-groups",List.of())) {
            if (!(value instanceof String name) || !name.matches("[a-z][a-z0-9_-]{0,23}") ||
                    !roles.add(name) || roles.size()>8) throw new IllegalArgumentException("permission-groups 无效");
        }
        var chat=new HashSet<String>();
        for (Object value:(List<?>)cfg.getOrDefault("chat-servers",List.of())) {
            if (!(value instanceof String name) || !nodes.containsKey(name) || !chat.add(name))
                throw new IllegalArgumentException("chat-servers 无效");
        }
        var words=new ArrayList<String>();
        for (Object value:(List<?>)cfg.getOrDefault("chat-filter",List.of())) {
            if (!(value instanceof String word) || word.isBlank() || word.length()>64 || words.size()>=128)
                throw new IllegalArgumentException("chat-filter 无效");
            words.add(FanCraftVelocity.normalizeChat(word));
        }
        return new Catalog(port,main,waiting,timeout,Collections.unmodifiableMap(nodes),Set.copyOf(roles),
                Set.copyOf(chat),List.copyOf(words),batch,Map.copyOf(routes));
    }
    private static void fields(Map<?,?> map,String... names) {
        if (!Set.of(names).containsAll(map.keySet())) throw new IllegalArgumentException("未知配置项");
    }
    private static String field(Map<?,?> map,String key,String fallback) {
        if (!map.containsKey(key)) return fallback;
        String value=(String)map.get(key);
        if (value==null || value.length()>64) throw new IllegalArgumentException("配置字段无效 "+key);
        return value;
    }
}
