package cn.fancraft.lobby.api;

import java.util.List;

/** 不可变变量值，expiresAt 为 Unix 毫秒，0 表示永久。列表只允许有界标量。 */
public record StoredValue(Object value,long expiresAt) {
    public StoredValue {
        if (expiresAt<0) throw new IllegalArgumentException("负过期时间");
        if (value instanceof List<?> list && list.size()<=32)
            value=list.stream().map(StoredValue::scalar).toList();
        else value=scalar(value);
    }

    private static Object scalar(Object x) {
        if (x instanceof Integer n) return n.longValue();
        if (x instanceof Long || x instanceof Boolean || x instanceof Double d && Double.isFinite(d)
                || x instanceof String s && s.length()<=512) return x;
        throw new IllegalArgumentException("无效变量类型或超长");
    }

    public boolean expired(long now) { return expiresAt!=0 && now>=expiresAt; }
    public static String key(String name) {
        if (name==null || !name.matches("[a-z][a-z0-9_]{0,47}"))
            throw new IllegalArgumentException("无效变量名");
        return name;
    }
}
