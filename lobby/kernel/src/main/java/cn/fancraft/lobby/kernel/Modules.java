package cn.fancraft.lobby.kernel;

import cn.fancraft.lobby.api.ModuleSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Consumer;

/** 生命周期操作串行执行。运行期每次启用使用全新的注册作用域。 */
public final class Modules implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(Modules.class);
    public enum State { NEW, LOADED, RUNNING, DEGRADED, STOPPED, FAILED }
    public record Status(String id, State state, ModuleSpec spec, String detail, Map<String,Integer> resources,
                         long calls, long nanos, long changedAt) {}
    public interface Context {
        <T> void on(Class<T> type, Consumer<T> consumer);
        void own(String kind, Runnable release);
    }

    private final class Slot {
        final ModuleSpec spec;
        final Consumer<Context> start;
        State state = State.NEW;
        ResourceScope scope;
        String error = "";
        int failures;
        long calls, nanos, changedAt;

        Slot(ModuleSpec spec, Consumer<Context> start) { this.spec = spec; this.start = start; }

        // 上一轮启用的回调只能接触自己的作用域，无法在重启后向新作用域注册资源。
        private final class Activation implements Context {
            private final ResourceScope owner = new ResourceScope();
            @Override public void own(String kind, Runnable release) { owner.own(kind,release); }
            @Override public <T> void on(Class<T> type, Consumer<T> consumer) {
                subscribe(owner,type,consumer);
            }
        }

        private <T> void subscribe(ResourceScope owner,Class<T> type,Consumer<T> consumer) {
            events.listen(owner, type, value -> {
                synchronized (Modules.this) {
                    if (owner != scope || !running()) return;
                    long t = System.nanoTime();
                    try {
                        consumer.accept(value);
                        failures = 0;
                    } catch (RuntimeException ex) {
                        LOG.error("模块 {} 事件处理异常", spec.id(), ex);
                        if (spec.essential()) throw ex;
                        if (++failures >= failureLimit) isolate(this, "连续异常，已熔断");
                    } finally { calls++; nanos += System.nanoTime()-t; }
                }
            });
        }

        boolean running() { return state==State.RUNNING || state==State.DEGRADED; }

        void stop(State target, String cause) {
            state=target;
            error=cause;
            changedAt=System.currentTimeMillis();
            if (scope!=null) {
                try { scope.close(); }
                catch (RuntimeException ex) {
                    state=State.FAILED;
                    error="资源回收失败";
                    LOG.error("模块 {} 回收失败",spec.id(),ex);
                    cleanupFailed=true;
                }
                scope=null;
            }
        }
    }

    private final Map<String,Slot> slots = new LinkedHashMap<>();
    private final List<Slot> order = new ArrayList<>();
    private final EventBus events;
    private final int failureLimit;
    private boolean started, closed, cleanupFailed;

    public Modules(EventBus events,int failureLimit) {
        this.events=events;
        this.failureLimit=failureLimit;
    }

    public synchronized void register(ModuleSpec spec, Consumer<Context> start) {
        if (started || closed || slots.putIfAbsent(spec.id(),new Slot(spec,start))!=null)
            throw new IllegalStateException("无法注册 "+spec.id());
    }

    private Slot get(String id) {
        Slot slot=slots.get(id);
        if (slot==null) throw new IllegalArgumentException("未知模块 "+id);
        return slot;
    }

    private void visit(Slot slot, LinkedHashSet<String> path) {
        if (order.contains(slot)) return;
        if (!path.add(slot.spec.id()))
            throw new IllegalStateException("循环依赖 "+String.join(" -> ",path)+" -> "+slot.spec.id());
        Set<String> dependencies=new TreeSet<>(slot.spec.required());
        dependencies.addAll(slot.spec.optional());
        for (String dep : dependencies) if (slots.containsKey(dep)) visit(get(dep),path);
        path.remove(slot.spec.id());
        order.add(slot);
        slot.state=State.LOADED;
    }

    public synchronized void start(Set<String> disabled) {
        if (started || closed) throw new IllegalStateException("生命周期状态错误");
        started=true;
        try {
            for (Slot slot:slots.values()) visit(slot,new LinkedHashSet<>());
            for (Slot slot:order) {
                if (!slot.spec.essential() && disabled.contains(slot.spec.id())) {
                    slot.stop(State.STOPPED,"配置停用");
                    continue;
                }
                try { enable(slot.spec.id()); }
                catch (RuntimeException ex) {
                    if (slot.spec.essential()) throw ex;
                    LOG.warn("可选模块 {} 未启用: {}",slot.spec.id(),slot.error);
                }
            }
        } catch (RuntimeException ex) {
            close();
            throw ex;
        }
    }

    private void refreshSoftDependencies() {
        for (Slot slot:order) if (slot.running()) {
            List<String> absent=slot.spec.optional().stream()
                    .filter(id -> !slots.containsKey(id) || !get(id).running()).sorted().toList();
            slot.state=absent.isEmpty()?State.RUNNING:State.DEGRADED;
            slot.error=absent.isEmpty()?"":"软依赖不可用 "+absent;
        }
    }

    public synchronized void enable(String id) {
        Slot slot=get(id);
        if (!started || closed) throw new IllegalStateException("模块管理器不可用");
        if (slot.running()) return;
        var activation=slot.new Activation();
        slot.scope=activation.owner;
        try {
            for (String dep:slot.spec.required()) {
                if (!slots.containsKey(dep) || !get(dep).running())
                    throw new IllegalStateException(id+" 需要 "+dep);
                if (slot.spec.essential() && !get(dep).spec.essential())
                    throw new IllegalStateException("核心模块不能强依赖可熔断模块 "+dep);
            }
            slot.failures=0;
            slot.start.accept(activation);
            slot.state=State.RUNNING;
            slot.changedAt=System.currentTimeMillis();
            refreshSoftDependencies();
        } catch (RuntimeException ex) {
            slot.stop(State.FAILED,ex.getClass().getSimpleName()+": "+ex.getMessage());
            throw ex;
        }
    }

    private void isolate(Slot slot,String why) {
        for (Slot other:order.reversed()) {
            if (other.running() && other.spec.required().contains(slot.spec.id()))
                isolate(other,"强依赖停用 "+slot.spec.id());
        }
        slot.stop(State.FAILED,why);
        refreshSoftDependencies();
    }

    public synchronized void disable(String id) {
        if (!started || closed) throw new IllegalStateException("模块管理器不可用");
        Slot slot=get(id);
        if (slot.spec.essential()) throw new IllegalStateException("核心模块禁止停用");
        for (Slot other:order) if (other.running() && other.spec.required().contains(id))
            throw new IllegalStateException("仍被 "+other.spec.id()+" 依赖");
        slot.stop(State.STOPPED,"手动停用");
        refreshSoftDependencies();
    }

    public synchronized List<Status> status() {
        return order.stream().map(s -> new Status(s.spec.id(),s.state,s.spec,s.error,
                s.scope==null?Map.of():s.scope.counts(),s.calls,s.nanos,s.changedAt)).toList();
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed=true;
        for (Slot slot:order.reversed()) if (slot.running()) slot.stop(State.STOPPED,"关闭");
        if (cleanupFailed) throw new IllegalStateException("模块资源未完全释放");
    }
}
