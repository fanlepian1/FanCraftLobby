package cn.fancraft.lobby;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.management.*;
import java.nio.file.*;
import java.util.*;
import net.minestom.server.instance.Instance;

/** 每秒采样进程驻留量；保留每个 tick 的原始耗时用于跨窗口分位数。 */
final class Metrics {
    private static final boolean WIN = System.getProperty("os.name").startsWith("Windows");
    private static final Runtime RT = Runtime.getRuntime();
    private StringJoiner ticks = new StringJoiner(";");
    private final List<GarbageCollectorMXBean> gc = ManagementFactory.getGarbageCollectorMXBeans();
    private final MemoryPoolMXBean meta = ManagementFactory.getMemoryPoolMXBeans().stream()
            .filter(x -> x.getName().equals("Metaspace")).findFirst().orElseThrow();
    private final BufferPoolMXBean direct = ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class)
            .stream().filter(x -> x.getName().equals("direct")).findFirst().orElseThrow();
    private final com.sun.management.OperatingSystemMXBean os =
            (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();

    private static class Windows {
        private static final MethodHandle READ = Linker.nativeLinker().downcallHandle(
                SymbolLookup.libraryLookup("kernel32", Arena.global()).find("K32GetProcessMemoryInfo").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.JAVA_INT,ValueLayout.ADDRESS,ValueLayout.ADDRESS,ValueLayout.JAVA_INT));
        static long workingSet() throws Throwable {
            try (Arena arena = Arena.ofConfined()) {
                var data = arena.allocate(72, 8);
                if ((int)READ.invokeExact(MemorySegment.ofAddress(-1L),data,72)==0)
                    throw new IllegalStateException("GetProcessMemoryInfo");
                return data.get(ValueLayout.JAVA_LONG,16);
            }
        }
    }

    static long resident() {
        try {
            if (WIN) return Windows.workingSet();
            for (var line : Files.readAllLines(Path.of("/proc/self/status")))
                if (line.startsWith("VmRSS:")) return Long.parseLong(line.split("\\s+")[1])*1024;
            throw new IllegalStateException("VmRSS missing");
        } catch (Throwable ex) { throw new IllegalStateException(ex); }
    }

    synchronized void tick(double ms) {
        ticks.add(Long.toString(Math.round(ms*1000)));
    }

    synchronized void report(Instance world, int moving, long moves, long opens, long pages, long picks, long joins) {
        long cycles=0, paused=0;
        for (var collector: gc) {
            cycles+=collector.getCollectionCount();
            paused+=collector.getCollectionTime();
        }
        System.out.println("SAMPLE "+System.currentTimeMillis()+","+resident()+","+world.getPlayers().size()+","+
                moving+","+moves+","+opens+","+pages+","+picks+","+joins+","+world.getChunks().size()+","+
                world.getEntities().size()+","+(RT.totalMemory()-RT.freeMemory())+","+RT.totalMemory()+","+
                meta.getUsage().getUsed()+","+direct.getMemoryUsed()+","+ManagementFactory.getThreadMXBean().getThreadCount()+
                ","+cycles+","+paused+","+os.getProcessCpuTime()+","+ticks);
        ticks = new StringJoiner(";");
    }
}
