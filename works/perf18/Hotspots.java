import java.nio.file.Path;
import java.util.*;
import jdk.jfr.consumer.*;

/** Aggregate a local flight recording. Do not export environment variables or stack arguments. */
public final class Hotspots {
    public static void main(String[] args) throws Exception {
        long begin=Long.parseLong(args[1]),end=Long.parseLong(args[2]);
        var runtime=new HashMap<String,Long>();
        var threads=new HashMap<String,Long>();
        var calls=new HashMap<String,Long>();
        var allocations=new HashMap<String,Long>();
        var blocks=new HashMap<String,Long>();
        try (var recording=new RecordingFile(Path.of(args[0]))) {
            while(recording.hasMoreEvents()) {
                var event=recording.readEvent();
                long time=event.getStartTime().toEpochMilli();
                if (time<begin || time>end) continue;
                String kind=event.getEventType().getName();
                if (!Set.of("jdk.ExecutionSample","jdk.ObjectAllocationSample","jdk.JavaMonitorEnter").contains(kind)) continue;
                var stack=event.getStackTrace();
                if (stack==null) continue;
                boolean cpu=kind.equals("jdk.ExecutionSample");
                if (cpu) {
                    var thread=event.getThread("sampledThread");
                    threads.merge(thread.getJavaName().replaceAll("[0-9]+","#"),1L,Long::sum);
                }
                var seen=new HashSet<String>();
                for (var frame:stack.getFrames()) {
                    var m=frame.getMethod();
                    var type=m.getType().getName();
                    if (cpu && type.startsWith("net.minestom.") && !type.contains("$$Lambda")) {
                        String site=type.substring(type.lastIndexOf('.')+1)+"."+m.getName();
                        if (seen.add(site)) runtime.merge(site,1L,Long::sum);
                    }
                    if (!type.startsWith("cn.fancraft.") || type.contains("$$Lambda")) continue;
                    String id=type.substring(type.lastIndexOf('.')+1)+"."+m.getName();
                    if (cpu && seen.add(id)) calls.merge(id,1L,Long::sum);
                    if (kind.equals("jdk.ObjectAllocationSample")) {
                        allocations.merge(id,event.getLong("weight"),Long::sum);
                        break;
                    }
                    if (kind.equals("jdk.JavaMonitorEnter")) {
                        blocks.merge(id,event.getDuration().toMillis(),Long::sum);
                        break;
                    }
                }
            }
        }
        show("CPU threads",threads);
        show("Minestom inclusive samples",runtime);
        show("CPU inclusive samples",calls);
        show("Estimated allocation bytes by nearest FCL method",allocations);
        show("Monitor contention ms",blocks);
    }
    private static void show(String title,Map<String,Long> values) {
        System.out.println(title);
        values.entrySet().stream().sorted(Map.Entry.<String,Long>comparingByValue().reversed()).limit(16)
                .forEach(e->System.out.println(e.getKey()+" "+e.getValue()));
    }
}
