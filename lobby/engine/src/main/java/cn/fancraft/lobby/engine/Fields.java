package cn.fancraft.lobby.engine;

import java.util.*;
import java.util.regex.Pattern;

/** 单节点消费式校验，解析完成后剩余的字段均为错误。 */
final class Fields {
    private final Map<String,Object> fields=new LinkedHashMap<>();
    private final String path;
    Fields(Object obj,String path) {
        this.path=path;
        if (!(obj instanceof Map<?,?> map)) throw bad("需要对象");
        map.forEach((k,v) -> {
            if (!(k instanceof String name) || v==null) throw bad("字段名须为字符串，值不能为空");
            fields.put(name,v);
        });
    }
    IllegalArgumentException bad(String what) { return new IllegalArgumentException(path+" / "+what); }
    void done() { if (!fields.isEmpty()) throw bad("未知字段 "+fields.keySet()); }
    boolean has(String key) { return fields.containsKey(key); }
    Object take(String key) {
        if (!has(key)) throw bad("缺少 "+key);
        return fields.remove(key);
    }
    Map<String,Object> all() { return Map.copyOf(fields); }
    String string(String key) {
        if (take(key) instanceof String s && !s.isBlank() && s.length()<=2048) return s;
        throw bad(key+" 需要非空字符串");
    }
    String or(String key,String fallback) { return has(key)?string(key):fallback; }
    boolean flag(String key) {
        if (!has(key)) return false;
        if (take(key) instanceof Boolean b) return b;
        throw bad(key+" 需要布尔值");
    }
    List<?> list(String key) {
        if (take(key) instanceof List<?> items && !items.isEmpty() && items.size()<=128) return items;
        throw bad(key+" 需要 1～128 项");
    }
    String node() {
        String node=string("permission");
        if (!node.matches("[a-z][a-z0-9.-]{0,95}")) throw bad("无效权限节点");
        return node;
    }
    double number(String key) {
        if (take(key) instanceof Number n && Double.isFinite(n.doubleValue())) return n.doubleValue();
        throw bad("无效数值 "+key);
    }
    private static final Pattern TIME=Pattern.compile("([1-9][0-9]{0,8})(ms|t|s|m|h|d)");
    Engine.Delay duration(String key) {
        var match=TIME.matcher(string(key));
        if (!match.matches()) throw bad(key+" 需要正时长 ms/t/s/m/h/d");
        long amount=Long.parseLong(match.group(1));
        String unit=match.group(2);
        long factor=switch (unit) {
            case "t" -> 50;
            case "ms" -> 1;
            case "s" -> 1000;
            case "m" -> 60_000;
            case "h" -> 3_600_000;
            case "d" -> 86_400_000;
            default -> throw new IllegalArgumentException();
        };
        long millis=Math.multiplyExact(amount,factor);
        if (millis>31_536_000_000L) throw bad("最长 365 天");
        return new Engine.Delay(unit.equals("t")?amount:millis,unit.equals("t"));
    }
    long millis(String key) {
        Engine.Delay delay=duration(key);
        if (delay.ticks()) throw bad(key+" 使用现实时间单位");
        return delay.amount();
    }
}
