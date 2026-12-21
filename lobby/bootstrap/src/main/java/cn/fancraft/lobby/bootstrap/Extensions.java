package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.api.FCLExtension;
import cn.fancraft.lobby.api.FCLExtension.Registration;
import cn.fancraft.lobby.api.FCLExtension.Event;
import cn.fancraft.lobby.api.FCLExtension.EventType;
import cn.fancraft.lobby.kernel.ResourceScope;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import java.io.*;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import java.util.jar.JarFile;

/** Trusted in-process code only. All callbacks are serialized by the gameplay owner. */
final class Extensions implements AutoCloseable {
    private final Gameplay host;
    private final boolean trusted;
    private final int limit;
    private final Map<String,Module> modules=new LinkedHashMap<>();
    private final Map<String,String> failures=new TreeMap<>();
    private int callDepth;
    private long errors,seconds;
    Extensions(Gameplay host,boolean trusted,int limit) {
        this.host=host;
        this.trusted=trusted;
        this.limit=limit;
    }
    static Map<String,Object> yaml(InputStream input) throws IOException {
        var options=new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setNestingDepthLimit(10);
        byte[] bytes=input.readNBytes(65537);
        if (bytes.length>65536) throw new IOException("配置超过 64 KiB");
        Map<String,Object> result=new Yaml(new SafeConstructor(options)).load(new ByteArrayInputStream(bytes));
        return Map.copyOf(result);
    }
    void start(Path root,Set<String> allowed) {
        Path dir=root.resolve("extensions");
        List<ExtensionPlan> order;
        try { order=ExtensionPlan.discover(Files.createDirectories(dir),allowed); }
        catch (IOException e) { Lobby.CONTROL.warn("扩展目录不可用，跳过可选扩展"); return; }
        for (var plan:order) {
            if (!modules.keySet().containsAll(plan.required())) {
                failures.put(plan.name(),"dependency");
                Lobby.CONTROL.warn("EXT {} 强依赖不可用",plan.name());
                continue;
            }
            Module module=new Module(plan,dir.resolve(plan.name()));
            try {
                module.open();
                modules.put(plan.name(),module);
                Lobby.CONTROL.info("EXT {} enabled",plan.name());
            } catch (Exception | LinkageError | AssertionError e) {
                failures.put(plan.name(),"startup");
                module.close();
                Lobby.CONTROL.warn("EXT {} 加载失败，已回收 {}",plan.name(),e.getClass().getSimpleName());
            }
        }
    }
    void validateReload(Set<String> changes) {
        for (var m:List.copyOf(modules.values())) {
            try { m.extension.validateReload(Set.copyOf(changes)); }
            catch (RuntimeException | AssertionError | LinkageError bad) {
                throw new IllegalArgumentException("扩展拒绝重载 "+m.name()+" "+bad.getClass().getSimpleName());
            }
        }
    }
    void emit(EventType type,Player player,Set<String> changes) {
        if (modules.isEmpty()) return;
        Event event=new Event(type,player==null?null:player.getUuid(),changes);
        var snapshot=List.copyOf(modules.values());
        for (var m:type==EventType.STOPPING?snapshot.reversed():snapshot) {
            var handlers=m.listeners.get(type);
            if (handlers!=null) for (var h:List.copyOf(handlers))
                if (h.active) m.call("listener-"+h.id,()->h.callback.accept(event));
        }
    }
    String describe() {
        var result=new StringBuilder("EXTENSIONS active="+modules.size()+" disabled="+failures);
        for (var m:modules.values()) result.append(" ").append(m.name()).append("[required=").append(m.plan.required())
                .append(",optional=").append(m.plan.optional()).append(",services=").append(m.services.keySet())
                .append(",resources=").append(m.owner.counts()).append("]");
        return result.toString();
    }
    void each(Consumer<FCLExtension> callback) {
        for (var m:List.copyOf(modules.values())) m.call("event",()->callback.accept(m.extension));
    }
    void tick() {
        seconds++;
        for (var m:List.copyOf(modules.values())) {
            m.call("tick",m.extension::tick);
            for (var job:List.copyOf(m.tasks)) if (seconds%job.period==0 && job.active)
                m.call("task",job.action);
        }
    }
    Boolean invoke(String provider,Player player,String key,Object input,boolean action) {
        var module=modules.get(provider);
        Boolean[] result={null};
        if (module!=null) module.call(action?"action":"condition",()->{
            if (action) result[0]=module.extension.action(player,key,input);
            else result[0]=module.extension.condition(player,key,input);
        });
        return result[0];
    }
    List<FCLExtension.RankingEntry> ranking(String provider,Player viewer,String source) {
        var module=modules.get(provider);
        var rows=new ArrayList<FCLExtension.RankingEntry>();
        if (module!=null) module.call("ranking",()->{
            var data=module.extension.ranking(viewer,source);
            if (data.size()>50) throw new IllegalArgumentException("排行榜上限 50 条");
            rows.addAll(List.copyOf(data));
        });
        return rows;
    }
    int itemFrame(String provider,Player player,String item,int size) {
        var module=modules.get(provider);
        int[] result={0};
        if (module!=null) module.call("itemFrame",()->{
            int frame=module.extension.itemFrame(player,item,size);
            if (frame<0 || frame>=size) throw new IllegalArgumentException("物品帧越界");
            result[0]=frame;
        });
        return result[0];
    }
    Set<Integer> entries(String provider,Player player,String menu,int size) {
        var result=new HashSet<Integer>();
        var module=modules.get(provider);
        if (module!=null) module.call("menuEntries",()->{
            var selected=module.extension.menuEntries(player,menu,size);
            if (selected.size()>size || selected.stream().anyMatch(i->i<0 || i>=size))
                throw new IllegalArgumentException("菜单下标越界");
            result.addAll(selected);
        });
        return result;
    }
    Object placeholder(Player p,String key) {
        for (var m:List.copyOf(modules.values())) {
            if (!key.startsWith("ext_"+m.namespace+"_") && !(m.name().equals("FCL-IP2Region") && key.startsWith("player_"))) continue;
            Object[] result={null};
            m.call("placeholder",()->{
                var value=m.extension.placeholder(p,key);
                if (value instanceof String text && text.length()<=512 || value instanceof Boolean ||
                        value instanceof Long || value instanceof Integer || value instanceof Double d && Double.isFinite(d))
                    result[0]=value;
            });
            if (result[0]!=null) return result[0];
        }
        return null;
    }
    String diagnostics() {
        var out=new StringBuilder(" extensions="+modules.size()+" extErrors="+errors+" isolated="+failures.size());
        for (var m:List.copyOf(modules.values())) {
            out.append(' ').append(m.name()).append("Resources=").append(m.owner.counts());
            if (ExtensionPlan.OFFICIAL.containsKey(m.name()))
                m.call("diagnostics",()->out.append(' ').append(m.extension.diagnostics()));
        }
        failures.forEach((name,why)->out.append(' ').append(name).append('=').append(why));
        return out.toString();
    }
    private void isolate(Module failed,String phase) {
        Set<String> blocked=new HashSet<>();
        blocked.add(failed.name());
        for (var m:modules.values()) if (!Collections.disjoint(m.plan.required(),blocked)) blocked.add(m.name());
        for (var m:List.copyOf(modules.values()).reversed()) if (blocked.contains(m.name())) {
            failures.put(m.name(),m==failed?phase:"dependency");
            modules.remove(m.name());
            m.close();
            Lobby.CONTROL.warn("EXT {} isolated cause={}",m.name(),failures.get(m.name()));
        }
    }
    @Override public void close() {
        for (var m:List.copyOf(modules.values()).reversed()) m.close();
        modules.clear();
    }
    private static class Handle implements Registration {
        volatile boolean active=true;
        final Runnable release;
        Handle(Runnable release) { this.release=release; }
        @Override public synchronized void close() {
            if (active) {
                active=false;
                release.run();
            }
        }
    }
    private static final class Listener extends Handle {
        final int id;
        final Consumer<Event> callback;
        Listener(int id,Consumer<Event> callback) { super(()->{});this.id=id;this.callback=callback; }
    }
    private static final class Job extends Handle {
        final int period;
        final Runnable action;
        Job(int period,Runnable action) { super(()->{}); this.period=period; this.action=action; }
    }
    private final class Module implements FCLExtension.Context {
        final ExtensionPlan plan;
        final Path dir;
        final String namespace;
        final ResourceScope owner=new ResourceScope();
        final Map<EventType,List<Listener>> listeners=new EnumMap<>(EventType.class);
        final List<Job> tasks=new ArrayList<>();
        final Map<String,UnaryOperator<String>> services=new HashMap<>();
        final Map<String,Integer> strikes=new HashMap<>();
        Map<String,Object> config=Map.of();
        FCLExtension extension;
        boolean registering,closed;
        int registrations;
        Module(ExtensionPlan plan,Path dir) {
            this.plan=plan;
            this.dir=dir;
            namespace=name().toLowerCase(Locale.ROOT).replace('-','_');
        }
        void open() throws Exception {
            var file=dir.resolve("config.yml");
            if (Files.isSymbolicLink(dir) || Files.isSymbolicLink(file)) throw new IOException("不允许配置链接");
            Files.createDirectories(dir);
            try (var jar=new JarFile(plan.file().toFile())) {
                var template=jar.getJarEntry("config.yml");
                if (Files.notExists(file) && template!=null) try (var in=jar.getInputStream(template)) {
                    byte[] bytes=in.readNBytes(65537);
                    if (bytes.length>65536) throw new IOException("配置过大");
                    Files.write(file,bytes,StandardOpenOption.CREATE_NEW);
                }
                if (Files.exists(file)) try (var in=Files.newInputStream(file)) { config=yaml(in); }
            }
            var loader=new URLClassLoader(new java.net.URL[]{plan.file().toUri().toURL()},FCLExtension.class.getClassLoader());
            owner.own("loader",()->{
                try { loader.close(); } catch (IOException e) { throw new UncheckedIOException(e); }
            });
            Class<?> entry=Class.forName(plan.main(),false,loader);
            if (entry.getClassLoader()!=loader) throw new IllegalArgumentException("非法入口");
            extension=entry.asSubclass(FCLExtension.class).getDeclaredConstructor().newInstance();
            extension.load(config);
            registering=true;
            try { extension.enable(this); }
            finally { registering=false; }
            if (!modules.keySet().containsAll(plan.required())) throw new IllegalStateException("依赖失效");
        }
        void call(String phase,Runnable action) {
            if (closed || callDepth>=8) return;
            callDepth++;
            try {
                action.run();
                strikes.remove(phase);
            } catch (RuntimeException | LinkageError | AssertionError e) {
                errors++;
                int count=strikes.merge(phase,1,Integer::sum);
                Lobby.CONTROL.warn("EXT {} {} failure={}/{} type={}",name(),phase,count,limit,e.getClass().getSimpleName());
                if (count>=limit) isolate(this,phase);
            } finally { callDepth--; }
        }
        private void reserve() {
            if (!registering || closed || ++registrations>64) throw new IllegalStateException("不可注册或超过资源上限");
        }
        @Override public String name() { return plan.name(); }
        @Override public Path directory() { return dir; }
        @Override public boolean trustedForwarding() { return trusted; }
        @Override public Map<String,Object> config() { return config; }
        @Override public boolean allowed(Player p,String node) {
            return !closed && host.current(p)!=null && host.permitted(p,node);
        }
        @Override public boolean interaction(Player p,String rule) {
            var user=host.current(p);
            return !closed && user!=null && user.travel.flag(rule);
        }
        @Override public Registration own(Runnable release) {
            reserve();
            var handle=new Handle(Objects.requireNonNull(release));
            owner.own("custom",()->{
                try { handle.close(); }
                catch (LinkageError | AssertionError e) { throw new IllegalStateException("扩展资源关闭异常",e); }
            });
            return handle;
        }
        @Override public Registration listen(EventType type,Consumer<Event> callback) {
            reserve();
            var listener=new Listener(registrations,Objects.requireNonNull(callback));
            listeners.computeIfAbsent(type,k->new ArrayList<>()).add(listener);
            owner.own("listener",listener::close);
            return listener;
        }
        @Override public Set<String> services(String provider) {
            if (closed || !(plan.required().contains(provider) || plan.optional().contains(provider))) return Set.of();
            var target=modules.get(provider);
            return target==null?Set.of():Set.copyOf(target.services.keySet());
        }
        @Override public Registration every(int seconds,Runnable callback) {
            reserve();
            if (seconds<1 || seconds>86400 || tasks.size()>=16) throw new IllegalArgumentException("任务超限");
            Job job=new Job(seconds,Objects.requireNonNull(callback));
            tasks.add(job);
            owner.own("task",job::close);
            return job;
        }
        @Override public void publish(String key,UnaryOperator<String> service) {
            reserve();
            if (!key.matches("[a-z][a-z0-9_-]{0,31}") || services.putIfAbsent(key,Objects.requireNonNull(service))!=null)
                throw new IllegalArgumentException("服务名称冲突");
            owner.own("service",()->services.remove(key));
        }
        @Override public Optional<String> query(String provider,String key,String input) {
            if (closed || input.length()>512 || !(plan.required().contains(provider) || plan.optional().contains(provider)))
                return Optional.empty();
            Module target=modules.get(provider);
            if (target==null) return Optional.empty();
            var fn=target.services.get(key);
            if (fn==null) return Optional.empty();
            String[] result={null};
            target.call("service",()->{
                String value=fn.apply(input);
                if (value!=null && value.length()<=512) result[0]=value;
            });
            return Optional.ofNullable(result[0]);
        }
        @Override public void command(String name,String permission,BiConsumer<Player,String> action) {
            reserve();
            if (!name.matches("[a-z][a-z0-9_-]{0,31}") || Set.of("server","fclretry").contains(name)
                    || permission!=null && !permission.matches("[a-z][a-z0-9.-]{0,95}"))
                throw new IllegalArgumentException("无效命令或权限");
            var command=host.community.register(name,List.of(),permission,false,(p,arg)->call("command",()->action.accept(p,arg)));
            owner.own("command",()->MinecraftServer.getCommandManager().unregister(command));
        }
        private String preferenceKey(String key) {
            if (name().equals("FCL-GSit") && key.equals("ride_allowed")) return key;
            if (!key.matches("[a-z][a-z0-9_]{0,31}")) throw new IllegalArgumentException("无效偏好键");
            return "e"+UUID.nameUUIDFromBytes(name().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString()
                    .replace("-","").substring(0,12)+"_"+key;
        }
        @Override public Object preference(Player p,String key) {
            var user=host.current(p);
            return closed || user==null?null:user.preference(preferenceKey(key));
        }
        @Override public void preference(Player p,String key,boolean value) {
            var user=host.current(p);
            if (!closed && user!=null) user.preference(preferenceKey(key),value);
        }
        @Override public void refreshDisplays(Player p) {
            synchronized (host) {
                var user=host.current(p);
                if (!closed && user!=null) user.view.invalidate();
            }
        }
        @Override public boolean openMenu(Player player,String menu) {
            synchronized (host) {
                var user=host.current(player);
                return !closed && user!=null && user.open(menu);
            }
        }
        @Override public Player online(String name) { return closed?null:host.online(name); }
        @Override public boolean visible(Player p,Player other) {
            var user=host.current(p);
            return !closed && user!=null && user.visible(other);
        }
        void close() {
            if (closed) return;
            closed=true;
            try { if (extension!=null) extension.close(); }
            catch (RuntimeException | LinkageError | AssertionError e) { Lobby.CONTROL.warn("EXT {} 关闭异常",name()); }
            try { owner.close(); }
            catch (RuntimeException e) { Lobby.CONTROL.warn("EXT {} 资源回收异常",name()); }
            tasks.clear();
            listeners.clear();
        }
    }
}
