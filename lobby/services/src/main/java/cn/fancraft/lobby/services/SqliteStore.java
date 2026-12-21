package cn.fancraft.lobby.services;

import cn.fancraft.lobby.api.PlayerStore;
import cn.fancraft.lobby.api.StoredValue;
import java.util.Map;
import java.util.HashMap;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import java.nio.file.Path;
import java.sql.*;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** 一个连接只在单一工作线程使用。写入异常后拒绝新写入，保留首个异常供诊断。 */
public final class SqliteStore implements PlayerStore {
    private final ThreadPoolExecutor writer;
    private final AtomicReference<Throwable> fault=new AtomicReference<>();
    private final int timeout;
    private Connection db;
    // Worker-owned, invalidated in the same queue as every profile write.
    private final java.util.LinkedHashMap<UUID,Profile> profiles=new java.util.LinkedHashMap<>(256,0.75f,true);
    private volatile long hits,misses;
    private volatile int cached;
    private Profile remember(Profile profile) {
        profiles.put(profile.id(),profile);
        if (profiles.size()>256) profiles.pollFirstEntry();
        cached=profiles.size();
        return profile;
    }
    private void forget(UUID id) { profiles.remove(id); cached=profiles.size(); }
    public String metrics() {
        return "dbCache="+cached+" dbHits="+hits+" dbMisses="+misses+" dbTasks="+writer.getCompletedTaskCount()+
                " dbFault="+(fault.get()==null?"none":fault.get().getClass().getSimpleName());
    }
    private final Yaml values=new Yaml(new SafeConstructor(new LoaderOptions()));
    private boolean closed;

    public SqliteStore(Path file,int capacity,int timeoutSeconds,boolean recovery) {
        timeout=timeoutSeconds;
        writer=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(capacity),
                Thread.ofPlatform().daemon().name("fcl-sqlite").factory());
        try {
            submit(() -> {
                db=DriverManager.getConnection("jdbc:sqlite:"+file.toAbsolutePath());
                try (Statement s=db.createStatement()) {
                    s.execute("PRAGMA busy_timeout=3000");
                    if (recovery) {
                        try (var check=s.executeQuery("PRAGMA quick_check")) {
                            if (!check.next() || !"ok".equals(check.getString(1)))
                                throw new SQLException("SQLite quick_check 失败");
                        }
                    }
                    s.execute("PRAGMA foreign_keys=ON");
                    s.execute("PRAGMA journal_mode=WAL");
                    s.execute("PRAGMA synchronous=FULL");
                    s.execute("PRAGMA cache_size=-2048");
                    s.execute("PRAGMA wal_autocheckpoint=512");
                    s.execute("PRAGMA journal_size_limit=8388608");
                    migrate(s);
                }
                return null;
            }).join();
        } catch (RuntimeException ex) {
            try { close(); } catch (RuntimeException cleanup) { ex.addSuppressed(cleanup); }
            throw ex;
        }
    }

    private void migrate(Statement s) throws SQLException {
        try (var version=s.executeQuery("PRAGMA user_version")) {
            if (!version.next()) throw new SQLException("无法读取数据库版本");
            int current=version.getInt(1);
            if (current>1) throw new SQLException("数据库版本较新，不能降级");
            if (current==1) {
                try (var probe=db.prepareStatement("SELECT uuid,name,visits,total_ms,first_join,last_join FROM players LIMIT 0")) {
                    probe.execute();
                }
                return;
            }
        }
        db.setAutoCommit(false);
        try {
            s.execute("""
                CREATE TABLE players(
                  uuid TEXT PRIMARY KEY, name TEXT NOT NULL,
                  visits INTEGER NOT NULL CHECK(visits>=0), total_ms INTEGER NOT NULL CHECK(total_ms>=0),
                  first_join INTEGER NOT NULL, last_join INTEGER NOT NULL, last_server TEXT
                )""");
            s.execute("""
                CREATE TABLE player_preferences(
                  uuid TEXT REFERENCES players(uuid), key TEXT, type TEXT NOT NULL, value TEXT NOT NULL,
                  PRIMARY KEY(uuid,key)
                )""");
            s.execute("""
                CREATE TABLE player_variables(
                  uuid TEXT REFERENCES players(uuid), namespace TEXT, key TEXT, type TEXT NOT NULL,
                  value TEXT NOT NULL, expires_at INTEGER, revision INTEGER NOT NULL,
                  PRIMARY KEY(uuid,namespace,key)
                )""");
            s.execute("""
                CREATE TABLE player_locations(
                  uuid TEXT REFERENCES players(uuid), world TEXT, x REAL, y REAL, z REAL, yaw REAL, pitch REAL,
                  revision TEXT, saved_at INTEGER, PRIMARY KEY(uuid,world)
                )""");
            s.execute("CREATE TABLE schema_versions(component TEXT PRIMARY KEY, version INTEGER, applied_at INTEGER)");
            s.execute("INSERT INTO schema_versions VALUES('core',1,unixepoch())");
            s.execute("PRAGMA user_version=1");
            db.commit();
        } catch (SQLException ex) {
            db.rollback();
            throw ex;
        } finally { db.setAutoCommit(true); }
    }

    private synchronized <T> CompletableFuture<T> submit(Callable<T> job) {
        if (closed) return CompletableFuture.failedFuture(new IllegalStateException("存储已关闭"));
        var result=new CompletableFuture<T>();
        try {
            writer.execute(() -> {
                if (fault.get()!=null) {
                    result.completeExceptionally(fault.get());
                    return;
                }
                try { result.complete(job.call()); }
                catch (Exception ex) {
                    fault.compareAndSet(null,ex);
                    result.completeExceptionally(ex);
                }
            });
        } catch (RejectedExecutionException ex) {
            fault.compareAndSet(null,ex);
            result.completeExceptionally(ex);
        }
        return result;
    }

    @Override public CompletableFuture<Profile> enter(UUID id,String name,long now) {
        return submit(() -> {
            try (var s=db.prepareStatement("""
                    INSERT INTO players(uuid,name,visits,total_ms,first_join,last_join) VALUES(?,?,1,0,?,?)
                    ON CONFLICT(uuid) DO UPDATE SET name=excluded.name, visits=visits+1,
                       last_join=MAX(last_join,excluded.last_join)
                    RETURNING name,visits,total_ms,first_join,last_join,last_server""")) {
                s.setString(1,id.toString());
                s.setString(2,name);
                s.setLong(3,now);
                s.setLong(4,now);
                try (var r=s.executeQuery()) {
                    if (!r.next()) throw new SQLException("入厅写入未返回档案");
                    return remember(profile(id,r));
                }
            }
        });
    }

    private static Profile profile(UUID id,ResultSet r) throws SQLException {
        return new Profile(id,r.getString(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5),r.getString(6));
    }

    public CompletableFuture<Void> lastServer(UUID id,String target) {
        return submit(() -> {
            forget(id);
            try (var s=db.prepareStatement("UPDATE players SET last_server=? WHERE uuid=?")) {
                s.setString(1,target);
                s.setString(2,id.toString());
                if (s.executeUpdate()!=1) throw new SQLException("玩家档案不存在");
            }
            return null;
        });
    }

    @Override public CompletableFuture<Optional<Profile>> lookup(UUID id) {
        return submit(() -> {
            var known=profiles.get(id);
            if (known!=null) { hits++;return Optional.of(known); }
            misses++;
            try (var s=db.prepareStatement("SELECT name,visits,total_ms,first_join,last_join,last_server FROM players WHERE uuid=?")) {
                s.setString(1,id.toString());
                try (var r=s.executeQuery()) {
                    return r.next()?Optional.of(remember(profile(id,r))):Optional.empty();
                }
            }
        });
    }

    @Override public CompletableFuture<Void> addTime(UUID id,long elapsedMillis) {
        if (elapsedMillis<0) throw new IllegalArgumentException("在线时长不能为负");
        return submit(() -> {
            forget(id);
            try (var s=db.prepareStatement("UPDATE players SET total_ms=total_ms+? WHERE uuid=?")) {
                s.setLong(1,elapsedMillis);
                s.setString(2,id.toString());
                if (s.executeUpdate()!=1) throw new SQLException("玩家档案不存在");
            }
            return null;
        });
    }

    /** 和玩家档案共用单写队列，重入读操作排在之前的写操作后。 */
    public CompletableFuture<Map<String,StoredValue>> variables(UUID id,long now) {
        return submit(() -> {
            Map<String,StoredValue> result=new HashMap<>();
            try (var clean=db.prepareStatement("DELETE FROM player_variables WHERE uuid=? AND namespace='fcl' AND expires_at>0 AND expires_at<=?")) {
                clean.setString(1,id.toString());
                clean.setLong(2,now);
                clean.executeUpdate();
            }
            try (var s=db.prepareStatement("SELECT key,value,expires_at FROM player_variables WHERE uuid=? AND namespace='fcl' LIMIT 129")) {
                s.setString(1,id.toString());
                try (var rows=s.executeQuery()) {
                    while (rows.next()) {
                        String data=rows.getString(2);
                        if (data.length()>131072 || result.size()>=128) throw new SQLException("玩家变量超出限制");
                        result.put(StoredValue.key(rows.getString(1)),new StoredValue(values.load(data),rows.getLong(3)));
                    }
                }
            }
            return Map.copyOf(result);
        });
    }

    /** null 表示显式删除。 */
    public CompletableFuture<Void> variable(UUID id,String key,StoredValue value) {
        StoredValue.key(key);
        return submit(() -> {
            String sql=value==null?"DELETE FROM player_variables WHERE uuid=? AND namespace='fcl' AND key=?":"""
                INSERT INTO player_variables(uuid,namespace,key,type,value,expires_at,revision)
                VALUES(?,'fcl',?,?,?,?,1)
                ON CONFLICT(uuid,namespace,key) DO UPDATE SET type=excluded.type,value=excluded.value,
                  expires_at=excluded.expires_at,revision=revision+1""";
            try (var s=db.prepareStatement(sql)) {
                s.setString(1,id.toString());
                s.setString(2,key);
                if (value!=null) {
                    s.setString(3,value.value() instanceof java.util.List<?>?"List":value.value().getClass().getSimpleName());
                    s.setString(4,values.dump(value.value()));
                    s.setLong(5,value.expiresAt());
                }
                s.executeUpdate();
            }
            return null;
        });
    }

    @Override public CompletableFuture<Void> flush() { return submit(() -> null); }
    public boolean healthy() { return fault.get()==null && !writer.isShutdown(); }
    public int queued() { return writer.getQueue().size(); }

    @Override public void close() {
        synchronized (this) {
            if (closed) return;
            closed=true;
            writer.shutdown();
        }
        try {
            if (!writer.awaitTermination(timeout,TimeUnit.SECONDS)) {
                writer.shutdownNow();
                throw new IllegalStateException("写入排空超时");
            }
            if (db!=null) db.close();
            if (fault.get()!=null) throw new IllegalStateException("存储存在未完成写入",fault.get());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("写入排空中断",ex);
        } catch (SQLException ex) {
            throw new IllegalStateException("无法关闭 SQLite",ex);
        }
    }
}
