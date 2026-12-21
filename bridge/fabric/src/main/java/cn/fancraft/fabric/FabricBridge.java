package cn.fancraft.fabric;

import cn.fancraft.protocol.Probe;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import java.lang.reflect.*;
import java.util.function.Consumer;

/** Fabric dedicated server adapter. Keep Minecraft classes out of the common protocol. */
public final class FabricBridge implements DedicatedServerModInitializer {
    private Probe probe;
    private ServerMetrics metrics;
    private int ticks;
    private long since;
    @Override public void onInitializeServer() {
        var loader=FabricLoader.getInstance();
        String version=loader.getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        try {
            Class<?> server=Class.forName("net.minecraft.server.MinecraftServer");
            metrics=ServerMetrics.resolve(server);
            System.getLogger("FCL").log(System.Logger.Level.INFO,"FanCraftBridge MC "+version+" tick="+metrics.tick().getName());
            hook("ServerLifecycleEvents","SERVER_STOPPING","ServerStopping",ignored -> probe.close());
            hook("ServerTickEvents","END_SERVER_TICK","EndTick",this::sample);
            probe=new Probe(loader.getConfigDir().resolve("fancraft"));
            since=System.nanoTime();
        } catch (ReflectiveOperationException e) { throw new IllegalStateException("无法绑定 Minecraft "+version+" 的采样接口，请检查游戏版本和 Fabric API",e); }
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
            probe.record(20e9/(now-since),metrics.mspt(server),metrics.whitelisted(server),
                    "fabric",metrics.online(server),metrics.capacity(server));
            since=now;
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
}
