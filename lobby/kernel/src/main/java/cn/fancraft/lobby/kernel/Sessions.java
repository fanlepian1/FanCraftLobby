package cn.fancraft.lobby.kernel;

import cn.fancraft.lobby.api.PlayerStore;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongSupplier;

/** 以实际连接对象作令牌。计时使用单调时钟，旧连接的回调无法操作新会话。 */
public final class Sessions<T> implements AutoCloseable {
    private final class Entry {
        final T token;
        long saved;
        boolean spawned;
        Entry(T token) { this.token=token; }
        void save(UUID id) {
            if (!spawned) return;
            long elapsed=(clock.getAsLong()-saved)/1_000_000;
            if (elapsed>0) {
                store.addTime(id,elapsed).exceptionally(error -> {
                    LOG.error("保存在线时长失败 {}",id,error);
                    return null;
                });
                saved+=elapsed*1_000_000;
            }
        }
    }
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(Sessions.class);
    private final HashMap<UUID,Entry> entries=new HashMap<>();
    private final PlayerStore store;
    private final int capacity;
    private final LongSupplier clock;
    private boolean closed;

    public Sessions(PlayerStore store,int capacity,LongSupplier clock) {
        this.store=store;
        this.capacity=capacity;
        this.clock=clock;
    }

    public synchronized boolean reserve(UUID id,T token) {
        if (closed || entries.size()>=capacity || entries.containsKey(id)) return false;
        entries.put(id,new Entry(token));
        return true;
    }

    public synchronized boolean current(UUID id,T token) {
        var entry=entries.get(id);
        return entry!=null && entry.token==token;
    }

    public synchronized CompletableFuture<PlayerStore.Profile> spawn(UUID id,T token,String name) {
        var entry=entries.get(id);
        if (!current(id,token) || entry.spawned)
            return CompletableFuture.failedFuture(new IllegalStateException("无效的会话"));
        entry.spawned=true;
        entry.saved=clock.getAsLong();
        return store.enter(id,name,System.currentTimeMillis());
    }

    public synchronized void leave(UUID id,T token) {
        if (current(id,token)) entries.remove(id).save(id);
    }
    public synchronized void checkpoint() { entries.forEach((id,entry) -> entry.save(id)); }
    public synchronized int online() { return (int) entries.values().stream().filter(e -> e.spawned).count(); }
    public synchronized int reserved() { return entries.size(); }
    @Override public synchronized void close() {
        closed=true;
        checkpoint();
        entries.clear();
    }
}
