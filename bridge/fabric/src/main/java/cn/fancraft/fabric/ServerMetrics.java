package cn.fancraft.fabric;

import java.lang.reflect.Method;

/** Resolved once at startup. Minecraft classes never appear in the bridge bytecode signatures. */
record ServerMetrics(Method tick,Method players,Method whitelist,Method count,Method max) {
    static ServerMetrics resolve(Class<?> server) throws NoSuchMethodException {
        Method nanos=optional(server,"getAverageTickTimeNanos");
        if (nanos!=null) {
            requireType(nanos,long.class);
            Method enabled=server.getMethod("isUsingWhitelist");
            requireType(enabled,boolean.class);
            var list=server.getMethod("getPlayerList");
            return bind(nanos,list,enabled,"getPlayerCount","getMaxPlayers");
        }
        // Intermediary on 1.20.3+ and 1.20.1/2 respectively. Both are milliseconds.
        Method millis=optional(server,"method_54832");
        if (millis==null) millis=server.getMethod("method_3830");
        requireType(millis,float.class);
        Method manager=server.getMethod("method_3760");
        Method enabled=manager.getReturnType().getMethod("method_14614");
        requireType(enabled,boolean.class);
        return bind(millis,manager,enabled,"method_14574","method_14592");
    }
    private static ServerMetrics bind(Method tick,Method manager,Method enabled,String current,String capacity) throws NoSuchMethodException {
        var online=manager.getReturnType().getMethod(current);
        var max=manager.getReturnType().getMethod(capacity);
        requireType(online,int.class);
        requireType(max,int.class);
        return new ServerMetrics(tick,manager,enabled,online,max);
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
        return tick.getReturnType()==long.class?value.longValue()/1_000_000.0:value.doubleValue();
    }
    boolean whitelisted(Object server) throws ReflectiveOperationException {
        return (boolean)whitelist.invoke(tick.getReturnType()==long.class?server:players.invoke(server));
    }
    int online(Object server) throws ReflectiveOperationException { return (int)count.invoke(players.invoke(server)); }
    int capacity(Object server) throws ReflectiveOperationException {
        return (int)max.invoke(players.invoke(server));
    }
}
