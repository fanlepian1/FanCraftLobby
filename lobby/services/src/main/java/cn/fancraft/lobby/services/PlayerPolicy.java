package cn.fancraft.lobby.services;

import java.util.*;

/** Immutable local policy. Only explicit, exact nodes can be granted or denied. */
public record PlayerPolicy(Map<String,Group> groups, Map<UUID,Set<String>> members,
                           Map<String,Badge> titles, Set<String> everyone) {
    public record Group(int weight,String prefix,String suffix,boolean proxy,
                        Set<String> parents,Set<String> allow,Set<String> deny) {}
    public record Badge(String text,String permission) {}
    public record Access(String primary,String prefix,String suffix,Set<String> groups,Set<String> allow,
                         Set<String> deny,boolean admin) {
        public boolean allowed(String node) { return admin || !deny.contains(node) && allow.contains(node); }
    }
    public Access resolve(UUID id,boolean local,Set<String> proxy,Set<String> defaults,boolean admin) {
        var active=new TreeSet<>(everyone);
        if (!local) {
            active.addAll(members.getOrDefault(id,Set.of()));
            for (String key:proxy) {
                var g=groups.get(key);
                if (g!=null && g.proxy) active.add(key);
            }
        }
        var allow=new HashSet<>(defaults);
        var deny=new HashSet<String>();
        var inherited=new TreeSet<String>();
        String first="default",prefix="",suffix="";
        int weight=Integer.MIN_VALUE;
        for (var key:active) {
            var group=groups.get(key);
            if (group.weight>weight) {
                weight=group.weight;
                first=key;
                prefix=group.prefix;
                suffix=group.suffix;
            }
            inherited.addAll(group.parents);
        }
        active.addAll(inherited);
        for (String key:active) {
            allow.addAll(groups.get(key).allow);
            deny.addAll(groups.get(key).deny);
        }
        return new Access(first,prefix,suffix,Collections.unmodifiableSet(active),Set.copyOf(allow),Set.copyOf(deny),!local && admin);
    }
    private static final String ID="[a-z][a-z0-9_-]{0,23}", NODE="[a-z][a-z0-9.-]{0,95}";
    private static IllegalArgumentException bad(String field) {
        return new IllegalArgumentException("configs/permissions.yml 无效字段或引用 "+field);
    }
    private static Map<?,?> section(Map<?,?> map,String key,int limit,String... fields) {
        if (!map.containsKey(key)) return Map.of();
        if (!(map.get(key) instanceof Map<?,?> data) || data.size()>limit) throw bad(key);
        if (fields.length>0 && !Set.of(fields).containsAll(data.keySet())) throw bad(key);
        return data;
    }
    private static String text(Object raw,String pattern,String field) {
        if (!(raw instanceof String s) || !s.matches(pattern)) throw bad(field);
        return s;
    }
    private static String label(Map<?,?> m,String key) {
        return m.containsKey(key)?text(m.get(key),"[^\\p{Cntrl}]{0,48}",key):"";
    }
    private static Set<String> list(Map<?,?> map,String key,String pattern) {
        if (!map.containsKey(key)) return Set.of();
        var result=new HashSet<String>();
        if (!(map.get(key) instanceof List<?> items)) throw bad(key);
        for (Object item:items) if (!result.add(text(item,pattern,key))) throw bad(key);
        return Set.copyOf(result);
    }
    private static Set<String> expand(String key,Map<String,Group> raw,Map<String,Group> done,Set<String> path) {
        if (done.containsKey(key)) return done.get(key).parents;
        var group=raw.get(key);
        if (group==null || !path.add(key)) throw bad("inherits "+key);
        var parents=new HashSet<>(group.parents);
        for (var parent:group.parents) parents.addAll(expand(parent,raw,done,path));
        path.remove(key);
        var result=Set.copyOf(parents);
        done.put(key,new Group(group.weight,group.prefix,group.suffix,group.proxy,result,group.allow,group.deny));
        return result;
    }
    static PlayerPolicy read(Map<?,?> root) {
        var raw=new HashMap<String,Group>();
        var groups=section(root,"groups",64);
        for (var key:groups.keySet()) {
            String id=text(key,ID,"groups");
            var m=section(groups,id,7,"weight","prefix","suffix","proxy","inherits","allow","deny");
            if (m.containsKey("proxy") && !(m.get("proxy") instanceof Boolean)) throw bad(id);
            Object weight=m.containsKey("weight")?m.get("weight"):0;
            if (!(weight instanceof Integer n) || n< -10000 || n>10000) throw bad(id);
            raw.put(id,new Group(n,label(m,"prefix"),label(m,"suffix"),Boolean.TRUE.equals(m.get("proxy")),
                    list(m,"inherits",ID),list(m,"allow",NODE),list(m,"deny",NODE)));
        }
        var done=new HashMap<String,Group>();
        for (var key:raw.keySet()) expand(key,raw,done,new HashSet<>());
        var users=new HashMap<UUID,Set<String>>();
        var members=section(root,"members",2048);
        for (var key:members.keySet()) {
            var name=text(key,"[a-fA-F0-9-]{36}","members");
            var id=UUID.fromString(name);
            var roles=list(members,name,ID);
            if (!id.toString().equalsIgnoreCase(name) || !done.keySet().containsAll(roles) || users.put(id,roles)!=null)
                throw bad("members");
        }
        var all=list(root,"default-groups",ID);
        if (!done.keySet().containsAll(all)) throw bad("default-groups");
        var titles=new TreeMap<String,Badge>();
        var badges=section(root,"titles",64);
        for (var key:badges.keySet()) {
            var name=text(key,ID,"titles");
            var m=section(badges,name,2,"text","permission");
            if (name.equals("none") || label(m,"text").isBlank()) throw bad(name);
            titles.put(name,new Badge(label(m,"text"),m.containsKey("permission")?text(m.get("permission"),NODE,name):null));
        }
        return new PlayerPolicy(Map.copyOf(done),Map.copyOf(users),Collections.unmodifiableMap(titles),all);
    }
}
