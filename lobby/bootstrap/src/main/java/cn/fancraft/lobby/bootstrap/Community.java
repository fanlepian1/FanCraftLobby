package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.*;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.command.builder.*;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.event.player.PlayerChatEvent;
import net.minestom.server.event.player.PlayerCommandEvent;
import java.util.*;
import java.util.function.BiConsumer;

/** All state except command discovery is owned by Gameplay. */
final class Community implements AutoCloseable {
    private final Gameplay host;
    private final List<Command> routes=new ArrayList<>();
    private final List<Command> fixed=new ArrayList<>();
    private FeaturePlan plan;
    private final Map<Player,State> states=new HashMap<>();
    private final ChatService chat;
    private long executed;
    private static final class State {
        long commandAt=Long.MIN_VALUE;
        final Map<String,Long> deadlines=new HashMap<>();
        final Map<String,Runnable> pending=new HashMap<>();
    }
    Community(Gameplay host,FeaturePlan plan) {
        this.host=host;
        chat=new ChatService(host,plan);
        this.plan=plan;
    }
    void start() {
        fixed.add(register("scoreboard",List.of(),null,false,(p,s)->{
            var u=host.current(p);
            if (u==null) return;
            boolean on=!u.view.enabled;
            u.preference("sidebar",on);
            u.view.enabled=on;
            u.view.board();
            p.sendMessage(on?"计分板已开启":"计分板已关闭");
        }));
        for (String command:List.of("profile","settings","badge","vanish","playerctl"))
            fixed.add(register(command,List.of(),switch(command) {
                case "vanish" -> "fcl.vanish";
                case "playerctl" -> "fcl.players.manage";
                default -> null;
            },false,(p,args)->host.current(p).control(command,args)));
        for (String command:List.of("channel","global","msg","reply","ignore","unignore","announce","language"))
            fixed.add(register(command,List.of(),command.equals("announce")?"fcl.announce":null,false,
                    (p,args)->chat.command(host.current(p),command,args)));
        for (String name:List.of("warp","warps","back","fly","portal"))
            fixed.add(register(name,List.of(),null,false,(p,args)->host.current(p).travel.command(name,args)));
        replace(plan);
    }
    void update(FeaturePlan next,Set<String> changed) {
        if (changed.contains("command") || changed.contains("shared")) replace(next);
        else {
            plan=new FeaturePlan(next.clock(),next.board(),next.tab(),next.chat(),next.messages(),plan.commands());
            if (changed.contains("permissions")) cancelPending();
        }
        chat.update(plan);
    }
    private void cancelPending() {
        for (var state:states.values()) {
            state.pending.values().forEach(Runnable::run);
            state.pending.clear();
            state.deadlines.keySet().retainAll(plan.commands().keySet());
        }
    }
    int routeCount() { return routes.size(); }
    private void replace(FeaturePlan next) {
        var manager=MinecraftServer.getCommandManager();
        for (var route:next.commands().values()) {
            var names=new ArrayList<>(route.aliases());
            names.add(route.name());
            for (String name:names) if (manager.commandExists(name) && !routes.contains(manager.getCommand(name)))
                throw new IllegalArgumentException("命令冲突 "+name);
        }
        var old=List.copyOf(routes);
        var previous=plan;
        routes.forEach(manager::unregister);
        routes.clear();
        plan=next;
        try {
            for (var r:next.commands().values()) routes.add(register(r.name(),r.aliases(),r.permission(),r.hidden(),
                    (p,args)->execute(p,r,args)));
        } catch (RuntimeException failure) {
            routes.forEach(manager::unregister);
            routes.clear();
            plan=previous;
            old.forEach(manager::register);
            routes.addAll(old);
            throw failure;
        }
        cancelPending();
    }
    Command register(String name,List<String> aliases,String permission,boolean hidden,BiConsumer<Player,String> action) {
        Command command=new Command(name,aliases.toArray(String[]::new));
        command.setCondition((sender,input) -> sender instanceof Player p &&
                (input!=null || !hidden && (permission==null || host.permitted(p,permission))));
        var args=ArgumentType.StringArray("args");
        var route=plan.commands().get(name);
        if (route!=null && !route.subcommands().isEmpty() || Set.of("warp","delwarp","portal","channel").contains(name)) {
            args.setSuggestionCallback((sender,ctx,suggestion)->{
                synchronized (host) {
                    if (!(sender instanceof Player p) || host.current(p)==null || permission!=null && !host.permitted(p,permission)) return;
                    var user=host.current(p);
                    if (route!=null && !user.matches(route.condition())) return;
                    var values=switch (name) {
                        case "portal" -> List.of("confirm","cancel");
                        case "channel" -> plan.chat().social().channels().values().stream()
                                .filter(c->c.permission()==null || user.allowed(c.permission())).map(MessagePlan.Channel::id).toList();
                        default -> route==null?user.travel.warps():List.copyOf(route.subcommands().keySet());
                    };
                    String input=suggestion.getInput();
                    for (var id:values) if (id.startsWith(input.substring(input.lastIndexOf(' ')+1)))
                        suggestion.addEntry(new net.minestom.server.command.builder.suggestion.SuggestionEntry(id));
                }
            });
        } else if (route!=null && route.argument().equals("player") || name.equals("msg") || name.equals("ignore") || name.equals("ride") || name.equals("ipinfo")) {
            args.setSuggestionCallback((sender,ctx,suggestion)->{
                synchronized (host) {
                    if (!(sender instanceof Player viewer) || permission!=null && !host.permitted(viewer,permission)) return;
                    var user=host.current(viewer);
                    if (user==null || route!=null && !user.matches(route.condition())) return;
                    String input=suggestion.getInput();
                    String prefix=input.substring(input.lastIndexOf(' ')+1);
                    for (var target:MinecraftServer.getConnectionManager().getOnlinePlayers())
                        if (user.visible(target) && target.getUsername().regionMatches(true,0,prefix,0,prefix.length()))
                            suggestion.addEntry(new net.minestom.server.command.builder.suggestion.SuggestionEntry(target.getUsername()));
                }
            });
        }
        CommandExecutor executor=(sender,ctx)->{
            synchronized (host) {
                if (!(sender instanceof Player p) || host.current(p)==null) return;
                if (permission!=null && !host.permitted(p,permission)) { p.sendMessage("没有权限。"); return; }
                action.accept(p,ctx.has(args)?String.join(" ",ctx.get(args)):"");
            }
        };
        command.setDefaultExecutor(executor);
        command.addSyntax(executor,args);
        MinecraftServer.getCommandManager().register(command);
        return command;
    }
    void guard(PlayerCommandEvent event) {
        Player p=event.getPlayer();
        String name=event.getCommand().split(" ",2)[0];
        if (!MinecraftServer.getCommandManager().commandExists(name)) {
            event.setCancelled(true);
            p.sendMessage("未知命令，请使用 /menu。");
            return;
        }
        if (host.current(p)==null) { event.setCancelled(true); return; }
        var state=states.computeIfAbsent(p,k -> new State());
        long now=System.nanoTime();
        if (now<state.commandAt && !host.permitted(p,"fcl.command.bypass")) {
            event.setCancelled(true);
            p.sendMessage("命令过于频繁。");
        } else state.commandAt=now+host.commandCooldown()*1_000_000L;
    }
    private void execute(Player p,FeaturePlan.Route route,String arg) {
        var user=host.current(p);
        if (user==null || plan.commands().get(route.name())!=route) return;
        if (!switch (route.argument()) {
            case "player" -> host.online(arg)!=null && user.visible(host.online(arg));
            case "number" -> arg.matches("-?[0-9]{1,12}");
            case "string" -> !arg.isBlank() && arg.length()<=128;
            default -> arg.isEmpty() || route.subcommands().containsKey(arg);
        }) { p.sendMessage("请检查命令参数。"); return; }
        if (!user.matches(route.condition(),arg,null)) { p.sendMessage("当前无法使用该命令。"); return; }
        var s=states.computeIfAbsent(p,k->new State());
        long now=System.nanoTime();
        if (s.pending.containsKey(route.name()) || now<s.deadlines.getOrDefault(route.name(),Long.MIN_VALUE)
                && !user.allowed("fcl.command.bypass")) { p.sendMessage("请稍后重试。"); return; }
        s.deadlines.put(route.name(),now+route.cooldown()*1_000_000L);
        var origin=p.getPosition();
        Runnable run=()->{
            s.pending.remove(route.name());
            if (user!=host.current(p) || route.permission()!=null && !user.allowed(route.permission())
                    || !user.matches(route.condition(),arg,null)) return;
            if (route.argument().equals("player")) {
                var target=host.online(arg);
                if (target==null || !user.visible(target)) return;
            }
            if (route.cancelOnMove() && p.getPosition().distanceSquared(origin)>.01) {
                p.sendMessage("移动已取消操作。"); return;
            }
            executed++;
            user.start(route.subcommands().getOrDefault(arg,route.action()),false,"command",arg);
        };
        if (route.delay()==0) run.run();
        else {
            p.sendMessage("操作已安排"+(route.cancelOnMove()?"，移动可取消。":"。"));
            s.pending.put(route.name(),user.later(new Engine.Delay(route.delay(),false),run));
        }
    }
    void move(Player p) {
        var state=states.get(p);
        if (state==null || state.pending.isEmpty()) return;
        state.pending.entrySet().removeIf(entry->{
            if (!plan.commands().get(entry.getKey()).cancelOnMove()) return false;
            entry.getValue().run();
            p.sendMessage("移动已取消操作。");
            return true;
        });
    }
    void announce(Player p,Gameplay.User user,boolean joined) {
        var template=joined?(user.first() && plan.chat().first()!=null?plan.chat().first():plan.chat().join()):plan.chat().quit();
        if (template==null || !plan.chat().mode().equals("local") || user.allowed("fcl.chat.silent")) return;
        var text=user.render(template);
        for (var viewer:MinecraftServer.getConnectionManager().getOnlinePlayers()) {
            var other=host.current(viewer);
            if (other!=null && viewer!=p && other.visible(p) && other.option("announcements")) viewer.sendMessage(text);
        }
    }
    void chat(PlayerChatEvent event) { chat.chat(event); }
    void changed(Gameplay.User user) { chat.changed(user); }
    void sync(Gameplay.User user) { chat.sync(user); }
    void relay() { chat.relay(); }
    String chatStats() { return chat.stats(); }
    void leave(Player p) { states.remove(p);chat.leave(p); }
    String diagnostics() { return chat.diagnostics()+" customCommands="+executed; }
    @Override public void close() {
        var manager=MinecraftServer.getCommandManager();
        fixed.forEach(manager::unregister);
        routes.forEach(manager::unregister);
        states.clear();
    }
}
