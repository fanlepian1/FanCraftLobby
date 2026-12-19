package cn.fancraft.lobby.services;

/** 5 秒一次。滞回阈值和连续观测避免因单次 GC 或转服高峰反复切换。 */
public final class Pressure {
    private int bad,good;
    private volatile int level;
    private volatile long peak;
    private volatile long samples;
    public int level() { return level; }
    public long peak() { return peak; }
    public long samples() { return samples; }
    public boolean sample(long bytes,double tps,double tickMs,int queued,int capacity) {
        peak=Math.max(peak,bytes);
        samples++;
        boolean stressed=bytes>=380L<<20 || tps<19 || tickMs>=50 || queued*4>=capacity*3;
        boolean stable=bytes>0 && bytes<350L<<20 && tps>=19.5 && tickMs<40 && queued*4<capacity;
        bad=stressed?bad+1:0;
        good=stable?good+1:0;
        if (bad>=3 && level<2) level++;
        else if (good>=6 && level>0) level--;
        else return false;
        good=bad=0;
        return true;
    }
    public String diagnostics() {
        return " pressure="+level+" displayFactor="+(1<<level)+" pressureSamples="+samples+
                " samplePeakBytes="+peak;
    }
}
