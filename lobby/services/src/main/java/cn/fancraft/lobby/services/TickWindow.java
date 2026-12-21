package cn.fancraft.lobby.services;

import java.util.Arrays;

/** 单次采集窗口内按 0.1 ms 向上取整，最后一个桶用窗口实际最大值作为上界。 */
public final class TickWindow {
    private final int[] buckets=new int[1001];
    public enum Stage { NPC_AND_INPUT, HOLOGRAM, DISPLAY, SECOND }
    private final long[] longest=new long[Stage.values().length];
    private final double[] recent=new double[1200];
    private int cursor,filled;
    private long count;
    private double total,peak;
    private long start=System.nanoTime();

    public synchronized void add(double millis) {
        if (!Double.isFinite(millis) || millis<0) return;
        buckets[(int)Math.min(1000,Math.ceil(millis*10))]++;
        recent[cursor]=millis;
        cursor=(cursor+1)%recent.length;
        if (filled<recent.length) filled++;
        total+=millis;
        peak=Math.max(peak,millis);
        count++;
    }

    /** Timings of scheduled callbacks include time waiting to enter Gameplay's monitor. */
    public Runnable measure(Stage stage,Runnable callback) {
        return ()->{
            long before=System.nanoTime();
            try { callback.run(); }
            finally {
                long elapsed=System.nanoTime()-before;
                synchronized(this) { longest[stage.ordinal()]=Math.max(longest[stage.ordinal()],elapsed); }
            }
        };
    }

    public record Summary(int ticks,double p95,double p99,double max,int over40,int over50) {
        public boolean overloaded() { return ticks>=100 && p99>40; }
        @Override public String toString() {
            if (ticks==0) return "rollingTicks=0 p99Ms=n/a";
            return "rollingTicks="+ticks+" p95Ms="+upper(p95)+" p99Ms="+upper(p99)+
                    " rollingMaxMs="+upper(max)+" over40="+over40+" over50="+over50;
        }
        private static double upper(double ms) { return Math.ceil(ms*1000)/1000; }
    }

    /** Console reads do not reset the rolling window or consume sample data. */
    public Summary summary() {
        double[] sample;
        synchronized(this) { sample=Arrays.copyOf(recent,filled); }
        int n=sample.length;
        if (n==0) return new Summary(0,Double.NaN,Double.NaN,Double.NaN,0,0);
        Arrays.sort(sample);
        int slow=0,late=0;
        for (double ms:sample) {
            if (ms>40) slow++;
            if (ms>50) late++;
        }
        return new Summary(n,sample[(95*n-1)/100],sample[(99*n-1)/100],sample[n-1],slow,late);
    }

    public synchronized String phases() {
        return "npcInputMaxMs="+longest[0]/1e6+" hologramMaxMs="+longest[1]/1e6+
                " displayMaxMs="+longest[2]/1e6+" secondMaxMs="+longest[3]/1e6;
    }
    public synchronized void reset() {
        drain();
        cursor=filled=0;
    }
    public synchronized String drain() {
        long end=System.nanoTime();
        StringBuilder out=new StringBuilder("windowNanos=").append(end-start).append(" ticks=").append(count)
                .append(' ').append(phases()).append(" totalMs=").append(total).append(" maxMs=").append(peak).append(" histogram=");
        for (int i=0;i<buckets.length;i++) if (buckets[i]!=0) out.append(i).append(':').append(buckets[i]).append(',');
        Arrays.fill(longest,0);
        Arrays.fill(buckets,0);
        total=peak=0;
        count=0;
        start=end;
        return out.toString();
    }
}
