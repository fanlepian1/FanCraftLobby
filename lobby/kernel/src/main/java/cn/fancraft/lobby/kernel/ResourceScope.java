package cn.fancraft.lobby.kernel;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.TreeMap;

/** 一个模块一次启用期间拥有的资源。先关闭入口，再逆序回收。 */
public final class ResourceScope implements AutoCloseable {
    private record Resource(String type, Runnable release) {}
    private final ArrayDeque<Resource> entries = new ArrayDeque<>();
    private volatile boolean closed;

    public synchronized void own(String type, Runnable release) {
        if (closed) {
            release.run();
            throw new IllegalStateException("作用域已关闭");
        }
        entries.push(new Resource(type, release));
    }

    public boolean active() { return !closed; }

    public synchronized Map<String,Integer> counts() {
        var counts = new TreeMap<String,Integer>();
        entries.forEach(r -> counts.merge(r.type(), 1, Integer::sum));
        return counts;
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        var failure = new IllegalStateException("资源回收失败");
        while (!entries.isEmpty()) {
            try { entries.pop().release().run(); }
            catch (RuntimeException ex) { failure.addSuppressed(ex); }
        }
        if (failure.getSuppressed().length > 0) throw failure;
    }
}
