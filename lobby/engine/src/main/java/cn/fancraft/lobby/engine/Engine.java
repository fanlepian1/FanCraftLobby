package cn.fancraft.lobby.engine;

import net.kyori.adventure.text.Component;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/** 单个玩家连接的执行环境。平台保证在会话逻辑上下文中串行调用，包括延时恢复。 */
public final class Engine implements AutoCloseable {
    public enum Result { SUCCESS, DENIED, CANCELLED, TIMEOUT, FAILED, LIMIT }
    public record Delay(long amount,boolean ticks) {}
    public interface Actor {
        boolean active();
        boolean allowed(String permission);
        Object read(String key);
        boolean effect(String action,String target,Component message,Program.RenderedItem item);
        /** 回调不得同步执行，返回取消动作。 */
        Runnable later(Delay delay,Runnable callback);
        default long now() { return System.currentTimeMillis(); }
        default long nanos() { return System.nanoTime(); }
        default void failure(String group,RuntimeException cause) {}
    }
    private final Actor actor;
    private final Variables vars;
    private Program program;
    private final Set<Run> waiting=new HashSet<>();
    private final Map<String,Long> cooldowns=new HashMap<>();
    private long interactions;
    private long menuVersion;
    private boolean closed;

    public Engine(Actor actor,Variables vars,Program program) {
        this.actor=actor;
        this.vars=vars;
        this.program=program;
    }

    public CompletableFuture<Result> start(String group) {
        return start(group,false);
    }
    public CompletableFuture<Result> start(String group,boolean menu) {
        Run run=new Run(group,menu);
        run.execute(true);
        return run.outcome.copy();
    }

    /** 渲染不会触发动作、消耗冷却或增加统计。 */
    public Component render(Template template) { return template.render(new Run("",false)::read); }
    public boolean matches(Program.Rule condition) {
        return condition==null || Boolean.TRUE.equals(new Run("",false).evaluate(condition));
    }
    public Program.RenderedItem item(String id) { return program.items().get(id).render(new Run("",false)::read); }
    public void openMenu() { closeMenu(); vars.openMenu(); }
    public void closeMenu() {
        menuVersion++;
        for (var run:List.copyOf(waiting)) if (run.menu) run.finish(Result.CANCELLED);
        vars.closeMenu();
    }

    public int pending() { return waiting.size(); }
    public void cancel(String entry) {
        for (var run:List.copyOf(waiting)) if (run.entry.equals(entry)) run.finish(Result.CANCELLED);
    }

    public void replace(Program next) {
        for (var run:List.copyOf(waiting)) run.finish(Result.CANCELLED);
        program=next;
        closeMenu();
    }
    @Override public void close() {
        closed=true;
        replace(program);
    }

    public final class Run {
        private final String entry;
        private final Object argument;
        private final boolean menu;
        private final long originalMenu=menuVersion;
        private final Program generation=program;
        private final Variables.Frame frame=vars.new Frame();
        private final long started=actor.nanos();
        private final Set<String> permissions=new HashSet<>();
        private final ArrayDeque<Program.Step> queue=new ArrayDeque<>();
        private final CompletableFuture<Result> outcome=new CompletableFuture<>();
        private final Map<String,Double> rolls=new HashMap<>();
        private Runnable cancel,timeout;
        private int remaining=128;
        private int evaluations=1024,depth;

        Run(String entry,boolean menu) {
            this.entry=entry;
            this.argument=entry.isEmpty()?null:actor.read("argument");
            this.menu=menu;
        }

        private void finish(Result result) {
            if (outcome.isDone()) return;
            if (cancel!=null) cancel.run();
            if (timeout!=null) timeout.run();
            waiting.remove(this);
            queue.clear();
            outcome.complete(result);
        }

        private void execute(boolean first) {
            if (outcome.isDone()) return;
            waiting.remove(this);
            cancel=null;
            try {
                if (closed || generation!=program || !actor.active()) { finish(Result.CANCELLED); return; }
                if (first) call(entry);
                else if (permissions.stream().anyMatch(node -> !actor.allowed(node))) { deny(); return; }
                while (!outcome.isDone() && cancel==null) {
                    if (actor.nanos()-started>=60_000_000_000L) { finish(Result.TIMEOUT); return; }
                    if (closed || generation!=program || !actor.active()) { finish(Result.CANCELLED); return; }
                    if (queue.isEmpty()) { finish(Result.SUCCESS); return; }
                    if (--remaining<0) { finish(Result.LIMIT); return; }
                    queue.removeFirst().run(this);
                }
            } catch (RuntimeException ex) {
                finish(Result.FAILED);
                actor.failure(entry,ex);
            }
        }

        public void deny() { finish(Result.DENIED); }
        void call(String id) {
            var group=generation.groups().get(id);
            if (group==null || group.permission()!=null && !authorized(group.permission())) { deny(); return; }
            prepend(group.steps());
        }
        void prepend(List<Program.Step> steps) {
            for (var step:steps.reversed()) queue.addFirst(step);
        }
        void delay(Delay delay) {
            if (menu && originalMenu!=menuVersion) { finish(Result.CANCELLED); return; }
            if (waiting.size()>=32) { finish(Result.LIMIT); return; }
            waiting.add(this);
            if (timeout==null) {
                long left=60_000-(actor.nanos()-started)/1_000_000;
                timeout=actor.later(new Delay(Math.max(left,1),false),() -> finish(Result.TIMEOUT));
            }
            cancel=actor.later(delay,() -> execute(false));
        }
        boolean authorized(String permission) {
            if (!actor.allowed(permission)) return false;
            permissions.add(permission);
            return true;
        }
        void deliver(String type,String target,Template text) {
            Program.RenderedItem item=null;
            if (type.equals("give") || type.equals("remove"))
                item=generation.items().get(target).render(this::read);
            if (!actor.effect(type,target,text==null?null:text.render(this::read),item)) deny();
        }
        void write(Variables.Key key,String op,Object value,long ttl) {
            frame.write(key,op,value,ttl,actor.now());
        }
        void branch(Program.Rule condition,List<Program.Step> yes,List<Program.Step> no) {
            rolls.clear();
            var result=condition.test(this);
            if (outcome.isDone()) return;
            if (result==null) deny();
            else prepend(result?yes:no);
        }
        Boolean evaluate(Program.Rule rule) {
            if (outcome.isDone()) return null;
            if (--evaluations<0 || depth>=16) { finish(Result.LIMIT); return null; }
            depth++;
            try { return rule.test(this); }
            finally { depth--; }
        }
        double roll(String key) { return rolls.computeIfAbsent(key,k -> ThreadLocalRandom.current().nextDouble()); }
        boolean available(String key) { return cooldowns.getOrDefault(key,0L)<=actor.now(); }
        void cooldown(String key,long duration) {
            cooldowns.values().removeIf(expiry -> expiry<=actor.now());
            if (!available(key) || cooldowns.size()>=128) { deny(); return; }
            cooldowns.put(key,actor.now()+duration);
        }
        void count() { interactions++; }
        ZonedDateTime time() { return Instant.ofEpochMilli(actor.now()).atZone(generation.zone()); }
        public Object read(String name) {
            if (name.equals("argument")) return argument;
            if (name.equals("interactions")) return interactions;
            if (name.startsWith("var_"))
                return frame.get(Variables.Key.parse(name.substring(4).replaceFirst("_",".")),actor.now());
            if (name.startsWith("time_") || name.startsWith("date_"))
                return time().format(DateTimeFormatter.ofPattern(name.substring(5)));
            return actor.read(name);
        }
    }
}
