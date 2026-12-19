package cn.fancraft.fabric;

import cn.fancraft.protocol.Probe;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import java.lang.reflect.*;
import java.util.function.Consumer;

/** Dedicated 1.21.11 intermediary names. Keep Minecraft classes out of the common protocol. */
public final class FabricBridge implements DedicatedServerModInitializer {
    private Probe probe;
    private Method tickTime,manager,whitelist;
    private int ticks;
    private long since;
    @Override public void onInitializeServer() {
        try {
            Class<?> server=Class.forName("net.minecraft.server.MinecraftServer");
            tickTime=server.getMethod("method_54832");
            manager=server.getMethod("method_3760");
            whitelist=manager.getReturnType().getMethod("method_14614");
            hook("ServerLifecycleEvents","SERVER_STOPPING","ServerStopping",ignored -> probe.close());
            hook("ServerTickEvents","END_SERVER_TICK","EndTick",this::sample);
            probe=new Probe(FabricLoader.getInstance().getConfigDir().resolve("fancraft"));
            since=System.nanoTime();
        } catch (ReflectiveOperationException e) { throw new IllegalStateException("需要 Fabric API 和 MC 1.21.11",e); }
    }
    private static void hook(String owner,String field,String type,Consumer<Object> callback) throws ReflectiveOperationException {
        String path="net.fabricmc.fabric.api.event.lifecycle.v1."+owner;
        var event=Class.forName(path).getField(field).get(null);
        var listener=Class.forName(path+"$"+type);
        var proxy=Proxy.newProxyInstance(listener.getClassLoader(),new Class<?>[]{listener},(p,m,args) -> {
            if (m.getDeclaringClass()==Object.class) return switch (m.getName()) {
                case "hashCode" -> System.identityHashCode(p);
                case "equals" -> p==args[0];
                default -> "FanCraftBridge";
            };
            callback.accept(args[0]);
            return null;
        });
        Class.forName("net.fabricmc.fabric.api.event.Event").getMethod("register",Object.class).invoke(event,proxy);
    }
    private void sample(Object server) {
        if (++ticks%20!=0) return;
        long now=System.nanoTime();
        try {
            probe.record(20e9/(now-since),((Number)tickTime.invoke(server)).doubleValue(),
                    (boolean)whitelist.invoke(manager.invoke(server)));
            since=now;
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
}
