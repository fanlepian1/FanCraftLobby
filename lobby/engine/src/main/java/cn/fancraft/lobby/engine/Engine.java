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
        default Boolean extensionCondition(String provider,String key,Object input) { return null; }
        default boolean extensionAction(String provider,String key,Object input) { return false; }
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
    private int nesting;

    public Engine(Actor actor,Variables vars,Program program) {
        this.actor=actor;
        this.vars=vars;
        this.program=program;
    }

    public CompletableFuture<Result> start(String group) {
        return start(group,false);
    }
    public CompletableFuture<Result> start(String group,boolean menu) {
        return start(group,menu,menu?"menu":"api",actor.read("argument"));
    }
    public CompletableFuture<Result> start(String group,boolean menu,String source,Object argument) {
        if (nesting>=8) return CompletableFuture.completedFuture(Result.LIMIT);
        nesting++;
        try {
            Run run=new Run(group,menu);
            run.source=source;
            run.argument=argument;
            run.execute(true);
            return run.outcome.copy();
        } finally { nesting--; }
    }

    /** 渲染不会触发动作、消耗冷却或增加统计。 */
    // Formatting a simple label must not construct an action queue, variable frame or future.
    private java.util.function.Function<String,Object> reader(Template template) {
        return template.needsRun()?new Run("",false)::read:actor::read;
    }
    public Component render(Template template) { return template.render(reader(template)); }
    public Component render(Template template,Map<String,Object> display) {
        var fallback=reader(template);
        return template.render(key->display.containsKey(key)?display.get(key):fallback.apply(key));
    }
    public boolean matches(Program.Rule condition) {
        return matches(condition,null,null);
    }
    public boolean matches(Program.Rule condition,Object argument,String chat) {
        if (condition==null) return true;
        var run=new Run("",false);
        run.argument=argument;
        run.chat=chat;
        return Boolean.TRUE.equals(condition.test(run)) && !run.outcome.isDone();
    }
    public Component chat(Template template,String text,Component name) {
        var run=new Run("",false);
        run.chat=text;
        return template.render(run::read,name);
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
        private Object argument;
        private String chat,source="render";
        private Map<String,Object> computed;
        private int index,calculating;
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
                    computed=null;
                    rolls.clear();
                    queue.removeFirst().run(this);
                }
            } catch (RuntimeException ex) {
                finish(Result.FAILED);
                actor.failure(entry,ex);
            }
        }

        void stop() { finish(Result.SUCCESS); }
        void repeat(int times,List<Program.Step> body) {
            iteration(1,times,index,body);
        }
        private void iteration(int current,int times,int previous,List<Program.Step> body) {
            if (current>times) { index=previous; return; }
            index=current;
            queue.addFirst(run->run.iteration(current+1,times,previous,body));
            prepend(body);
        }
        void call(String id,Program.Value parameter) {
            if (parameter!=null) {
                var previous=argument;
                var next=parameter.get(this);
                if (next==null) { deny(); return; }
                argument=next;
                // The child guard runs immediately, before the queue advances to another step.
                computed=null;
                queue.addFirst(run->run.argument=previous);
            }
            call(id);
        }
        public void deny() { finish(Result.DENIED); }
        void call(String id) {
            var group=generation.groups().get(id);
            if (group==null || group.permission()!=null && !authorized(group.permission())) { deny(); return; }
            if (group.guard()!=null && !Boolean.TRUE.equals(group.guard().test(this))) { deny(); return; }
            prepend(group.steps());
        }
        void prepend(List<Program.Step> steps) {
            for (var step:steps.reversed()) queue.addFirst(step);
        }
        void await(Program.Rule rule,long interval,long duration,List<Program.Step> expired) {
            poll(rule,interval,actor.nanos()+duration*1_000_000L,expired);
        }
        private void poll(Program.Rule rule,long interval,long deadline,List<Program.Step> expired) {
            long left=deadline-actor.nanos();
            if (left<=0) {
                if (expired==null) finish(Result.TIMEOUT);
                else prepend(expired);
                return;
            }
            if (Boolean.TRUE.equals(rule.test(this)) || outcome.isDone()) return;
            queue.addFirst(run->run.poll(rule,interval,deadline,expired));
            delay(new Delay(Math.min(interval,(left+999_999L)/1_000_000L),false));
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
        private List<Program.Step> success,rejected;
        void effect(Program.Step step,List<Program.Step> yes,List<Program.Step> no) {
            success=yes;
            rejected=no;
            try { step.run(this); }
            finally { success=null; rejected=null; }
        }
        void delivered(boolean accepted) {
            if (accepted) {
                if (success!=null) prepend(success);
            } else if (rejected!=null) prepend(rejected);
            else deny();
        }
        Boolean extensionCondition(String provider,String name,Object input) {
            return input==null?null:actor.extensionCondition(provider,name,input);
        }
        void extensionAction(String provider,String name,Object input) {
            if (!outcome.isDone()) delivered(input!=null && actor.extensionAction(provider,name,input));
        }
        void deliver(String type,String target,Template text) {
            Program.RenderedItem item=null;
            if (type.equals("give") || type.equals("remove"))
                item=generation.items().get(target).render(this::read);
            Component message=text==null?null:text.render(this::read);
            if (!outcome.isDone()) delivered(actor.effect(type,target,message,item));
        }
        Long ttl(Variables.Key key) { return frame.remaining(key,actor.now()); }
        void write(Variables.Key key,String op,Program.Value operand,long ttl) {
            Object value=operand==null?null:operand.get(this);
            if (outcome.isDone()) return;
            if (operand!=null && value==null) { deny(); return; }
            frame.write(key,op,value,ttl,actor.now());
        }
        void branch(Program.Rule condition,List<Program.Step> yes,List<Program.Step> no) {
            rolls.clear();
            var result=condition.test(this);
            if (outcome.isDone()) return;
            if (result==null) deny();
            else prepend(result?yes:no);
        }
        boolean spend() {
            if (outcome.isDone()) return false;
            if (--evaluations>=0) return true;
            finish(Result.LIMIT);
            return false;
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
        ZonedDateTime time(ZoneId zone) { return zone==null?time():time().withZoneSameInstant(zone); }
        public Object read(String name) {
            if (name.equals("action_source")) return source;
            if (name.equals("action_group")) return entry;
            if (name.equals("repeat_index")) return index;
            if (name.equals("chat_message")) return chat;
            if (name.startsWith("calc_")) {
                String id=name.substring(5);
                if (computed!=null && computed.containsKey(id)) return computed.get(id);
                var expression=generation.derived().get(id);
                if (expression==null || calculating>=16 || !spend()) return null;
                calculating++;
                try {
                    var value=expression.get(this);
                    if (computed==null) computed=new HashMap<>();
                    computed.put(id,value);
                    return value;
                }
                finally { calculating--; }
            }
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
