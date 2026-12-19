package cn.fancraft.lobby.services;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.management.*;
import java.nio.file.*;

/** 在控制台或后台监测线程采样，缺少平台接口时标记不可用，不能用堆占用代替进程内存。 */
public final class ProcessMetrics {
    private ProcessMetrics() {}

    // 仅服务端 JAR 声明本地访问权限，限制在 64 位 Windows 读取本进程的只读计数器。
    @SuppressWarnings("restricted")
    private static final class Windows64 {
        private static final MethodHandle READ=Linker.nativeLinker().downcallHandle(
                SymbolLookup.libraryLookup("kernel32",Arena.global()).find("K32GetProcessMemoryInfo").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.JAVA_INT,ValueLayout.ADDRESS,ValueLayout.ADDRESS,ValueLayout.JAVA_INT));

        static long workingSet() throws Throwable {
            try (Arena arena=Arena.ofConfined()) {
                // 64 位 PROCESS_MEMORY_COUNTERS 的 WorkingSetSize 在偏移 16。
                var data=arena.allocate(72,8);
                if ((int)READ.invokeExact(MemorySegment.ofAddress(-1L),data,72)==0) return -1;
                return data.get(ValueLayout.JAVA_LONG,16);
            }
        }
    }

    public static long residentBytes() {
        try {
            String os=System.getProperty("os.name");
            if (os.startsWith("Windows") && ValueLayout.ADDRESS.byteSize()==8)
                return Windows64.workingSet();
            if (os.equals("Linux")) {
                for (var line:Files.readAllLines(Path.of("/proc/self/status")))
                    if (line.startsWith("VmRSS:")) return Long.parseLong(line.split("\\s+")[1])*1024;
            }
        } catch (VirtualMachineError fatal) { throw fatal; }
        catch (Throwable ignored) { /* 非必需指标 */ }
        return -1;
    }
    private static String resident() {
        long value=residentBytes();
        if (value<0) return "residentBytes=unavailable";
        return (System.getProperty("os.name").startsWith("Windows")?"workingSetBytes=":"rssBytes=")+value;
    }

    public static String extended() {
        long collections=0,elapsed=0;
        for (var gc:ManagementFactory.getGarbageCollectorMXBeans()) {
            collections+=Math.max(0,gc.getCollectionCount());
            elapsed+=Math.max(0,gc.getCollectionTime());
        }
        var heap=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        long meta=ManagementFactory.getMemoryPoolMXBeans().stream()
                .filter(m -> m.getName().equals("Metaspace")).mapToLong(m->m.getUsage().getUsed()).sum();
        long cpu=ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os
                ?os.getProcessCpuTime():-1;
        return "cpuNanos="+cpu+" gcCount="+collections+" gcMs="+elapsed+" heapBytes="+heap.getUsed()+
                " committedBytes="+heap.getCommitted()+" metaBytes="+meta;
    }

    public static String snapshot() {
        Runtime vm=Runtime.getRuntime();
        long direct=ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class).stream()
                .filter(pool -> pool.getName().equals("direct")).mapToLong(BufferPoolMXBean::getMemoryUsed).sum();
        return resident()+" heapUsedMiB="+((vm.totalMemory()-vm.freeMemory())>>20)+
                " heapMaxMiB="+(vm.maxMemory()>>20)+" directBytes="+direct+
                " threads="+ManagementFactory.getThreadMXBean().getThreadCount();
    }
}
