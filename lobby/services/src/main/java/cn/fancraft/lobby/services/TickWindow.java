package cn.fancraft.lobby.services;

import java.util.Arrays;

/** 单次采集窗口内按 0.1 ms 向上取整，最后一个桶用窗口实际最大值作为上界。 */
public final class TickWindow {
    private final int[] buckets=new int[1001];
    private long count;
    private double total,peak;
    private long start=System.nanoTime();

    public synchronized void add(double millis) {
        if (!Double.isFinite(millis) || millis<0) return;
        buckets[(int)Math.min(1000,Math.ceil(millis*10))]++;
        total+=millis;
        peak=Math.max(peak,millis);
        count++;
    }

    public synchronized String drain() {
        long end=System.nanoTime();
        StringBuilder out=new StringBuilder("windowNanos=").append(end-start).append(" ticks=").append(count)
                .append(" totalMs=").append(total).append(" maxMs=").append(peak).append(" histogram=");
        for (int i=0;i<buckets.length;i++) if (buckets[i]!=0) out.append(i).append(':').append(buckets[i]).append(',');
        Arrays.fill(buckets,0);
        total=peak=0;
        count=0;
        start=end;
        return out.toString();
    }
}
