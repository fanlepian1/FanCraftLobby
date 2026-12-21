package cn.fancraft.protocol;

import java.lang.management.ManagementFactory;
import java.nio.file.*;
import static cn.fancraft.protocol.Wire.*;

/** Sample on the platform thread. Expire data even when the socket thread survives a tick stall. */
public final class Probe implements AutoCloseable {
    private final Control client;
    private volatile Sample value;
    private volatile long measured;
    public Probe(Path folder) {
        client=new Control("bridge",() -> System.nanoTime()-measured<12_000_000_000L?value:null,
                () -> Files.exists(folder.resolve("maintenance")),update -> {},() -> {});
        client.start();
    }
    public void record(double tps,Double mspt,boolean whitelist,String platform,int players,int capacity) {
        var rt=Runtime.getRuntime();
        value=new Sample(Math.min(tps,20),mspt,(rt.totalMemory()-rt.freeMemory())>>20,
                ManagementFactory.getRuntimeMXBean().getUptime()/1000,whitelist,platform,players,capacity,rt.maxMemory()>>20);
        measured=System.nanoTime();
    }
    @Override public void close() { client.close(); }
}
