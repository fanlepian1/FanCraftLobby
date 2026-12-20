package cn.fancraft.fabric;

import java.lang.reflect.Method;

/** Resolved once at startup. Minecraft classes never appear in the bridge bytecode signatures. */
record ServerMetrics(Method tick,Method players,Method whitelist) {
    static ServerMetrics resolve(Class<?> server) throws NoSuchMethodException {
        Method nanos=optional(server,"getAverageTickTimeNanos");
        if (nanos!=null) {
            requireType(nanos,long.class);
            Method enabled=server.getMethod("isUsingWhitelist");
            requireType(enabled,boolean.class);
            return new ServerMetrics(nanos,null,enabled);
        }
        // Intermediary on 1.20.3+ and 1.20.1/2 respectively. Both are milliseconds.
        Method millis=optional(server,"method_54832");
        if (millis==null) millis=server.getMethod("method_3830");
        requireType(millis,float.class);
        Method manager=server.getMethod("method_3760");
        Method enabled=manager.getReturnType().getMethod("method_14614");
        requireType(enabled,boolean.class);
        return new ServerMetrics(millis,manager,enabled);
    }
    private static Method optional(Class<?> owner,String name) {
        try { return owner.getMethod(name); }
        catch (NoSuchMethodException absent) { return null; }
    }
    private static void requireType(Method method,Class<?> type) throws NoSuchMethodException {
        if (method.getReturnType()!=type) throw new NoSuchMethodException("Unexpected signature: "+method);
    }
    double mspt(Object server) throws ReflectiveOperationException {
        Number value=(Number)tick.invoke(server);
        return players==null?value.longValue()/1_000_000.0:value.doubleValue();
    }
    boolean whitelisted(Object server) throws ReflectiveOperationException {
        return (boolean)whitelist.invoke(players==null?server:players.invoke(server));
    }
}
