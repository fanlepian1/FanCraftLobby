package cn.fancraft.ip2region;

import cn.fancraft.lobby.api.FCLExtension;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import net.minestom.server.entity.Player;
import org.lionsoul.ip2region.xdb.Searcher;

/** One serial worker owns the index, file handle and reload. No IP is written to storage or logs. */
public final class IP2Region implements FCLExtension {
    record Region(String country,String province,String city,String isp) {
        static Region parse(String raw,int version) {
            String[] fields=raw.split("[|]",-1);
            if (fields.length<5) throw new IllegalArgumentException("无效地域记录");
            for (int i=0;i<fields.length;i++) if (fields[i].equals("0") || fields[i].isBlank()) fields[i]=null;
            int province=version==2?2:1;
            return new Region(fields[0],fields[province],fields[province+1],fields[province+2]);
        }
        String detail() {
            return String.join(" · ",Objects.toString(country,"?"),Objects.toString(province,"?"),
                    Objects.toString(city,"?"),Objects.toString(isp,"?"));
        }
    }
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(128),Thread.ofPlatform().name("fcl-ip2region").daemon().factory());
    private final Map<Player,Optional<Region>> sessions=new ConcurrentHashMap<>();
    private final AtomicLong failures=new AtomicLong();
    private volatile String state="loading";
    private Context context;
    private Searcher searcher;
    private Path snapshot;
    private int version;
    private boolean publicCity,publicProvince,publicCountry;
    private record Cached(Region value,long expires) {}
    // Owned only by the single XDB worker. Keys stay in memory and never appear in diagnostics.
    private final LinkedHashMap<Inet4Address,Cached> cache=new LinkedHashMap<>(16,0.75f,true);
    private int capacity,ttl;
    private volatile long hits,queries;
    @Override public void enable(Context context) {
        this.context=context;
        publicCountry=(Boolean)context.config().getOrDefault("public-country",true);
        publicProvince=(Boolean)context.config().getOrDefault("public-province",true);
        capacity=(int)context.config().getOrDefault("cache-entries",0);
        ttl=(int)context.config().getOrDefault("cache-seconds",300);
        if (capacity<0 || capacity>4096 || ttl<1 || ttl>3600) throw new IllegalArgumentException("地域缓存范围无效");
        if (capacity>0) context.every(30,()->enqueue(()->cache.values().removeIf(v->System.nanoTime()>=v.expires())));
        publicCity=(Boolean)context.config().getOrDefault("public-city",false);
        context.command("ipinfo","fcl.ipinfo",(p,arg)->{
            Player target=arg.isBlank()?p:context.online(arg);
            String info=target==null || !context.visible(p,target)?"未知":sessions.getOrDefault(target,Optional.empty()).map(Region::detail).orElse("未知");
            p.sendMessage("归属地 · "+info);
        });
        reload();
    }
    @Override public void reload() {
        enqueue(()->{
            var path=context.directory().resolve("ip2region_v4.xdb");
            Path candidate=null;
            try {
                if (!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS) || Files.size(path)>256L*1024*1024) throw new IOException("XDB 过大");
                // Never keep the operator's source file open. RandomAccessFile locks replacement on Windows.
                var cache=Files.createDirectories(context.directory().resolve("cache"));
                candidate=Files.createTempFile(cache,"ipv4-",".xdb");
                Files.copy(path,candidate,StandardCopyOption.REPLACE_EXISTING);
                int next=validate(candidate);
                var db=Searcher.newWithVectorIndex(candidate.toString(),Searcher.loadVectorIndexFromFile(candidate.toString()));
                try { Region.parse(db.search("1.0.1.1"),next); }
                catch (Exception e) { db.close(); throw e; }
                release();
                snapshot=candidate;
                candidate=null;
                searcher=db;
                version=next;
                state="ready";
                sessions.keySet().forEach(this::lookup);
            } catch (Exception err) {
                failures.incrementAndGet();
                state=searcher==null?"unavailable":"retained";
            } finally {
                if (candidate!=null) delete(candidate);
            }
        });
    }
    static int validate(Path path) throws IOException {
        try (var file=new RandomAccessFile(path.toFile(),"r")) {
            byte[] header=new byte[20];
            file.readFully(header);
            int v=Searcher.getInt2(header,0);
            long start=Searcher.getIntLong(header,8),end=Searcher.getIntLong(header,12);
            if (v!=2 && v!=3 || v==3 && (Searcher.getInt2(header,16)!=4 || Searcher.getInt2(header,18)!=4) ||
                    start<524544 || end<start || (end-start)%14!=0 || end+14!=file.length())
                throw new IOException("无效 IPv4 XDB");
            return v;
        }
    }
    private void delete(Path file) {
        try { Files.deleteIfExists(file); }
        catch (IOException e) { failures.incrementAndGet(); }
    }
    private void release() {
        cache.clear();
        try { if (searcher!=null) searcher.close(); }
        catch (IOException e) { failures.incrementAndGet(); }
        if (snapshot!=null) delete(snapshot);
        snapshot=null;
        searcher=null;
    }
    private void enqueue(Runnable job) {
        try { worker.execute(job); }
        catch (RejectedExecutionException e) { failures.incrementAndGet(); }
    }
    @Override public void join(Player p) {
        if (!context.trustedForwarding()) return;
        sessions.put(p,Optional.empty());
        enqueue(()->lookup(p));
    }
    private void lookup(Player p) {
        if (searcher==null || !sessions.containsKey(p)) return;
        try {
            if (!(p.getPlayerConnection().getRemoteAddress() instanceof InetSocketAddress socket)
                    || !(socket.getAddress() instanceof Inet4Address addr) || addr.isLoopbackAddress() ||
                    addr.isSiteLocalAddress() || addr.isLinkLocalAddress() || addr.isAnyLocalAddress() || addr.isMulticastAddress()) return;
            var match=cache.get(addr);
            if (match!=null && System.nanoTime()<match.expires()) {
                hits++;
                sessions.replace(p,Optional.of(match.value()));
                return;
            }
            queries++;
            var region=Region.parse(searcher.search(addr.getHostAddress()),version);
            if (capacity>0) {
                cache.put(addr,new Cached(region,System.nanoTime()+ttl*1_000_000_000L));
                if (cache.size()>capacity) cache.pollFirstEntry();
            }
            sessions.replace(p,Optional.of(region));
        } catch (Exception e) { failures.incrementAndGet(); }
    }
    @Override public Object placeholder(Player p,String key) {
        var r=sessions.getOrDefault(p,Optional.empty()).orElse(null);
        if (r==null) return null;
        return switch (key) {
            case "player_country" -> publicCountry?r.country():null;
            case "player_province" -> publicProvince?r.province():null;
            case "player_city" -> publicCity?r.city():null;
            default -> null;
        };
    }
    @Override public void leave(Player p) { sessions.remove(p); }
    @Override public String diagnostics() { return "xdb="+state+" regionErrors="+failures.get()+" regionQueries="+queries+" regionHits="+hits; }
    @Override public void close() {
        sessions.clear();
        worker.getQueue().clear();
        enqueue(this::release);
        worker.shutdown();
        try { worker.awaitTermination(2,TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
