package cn.fancraft.lobby.bootstrap;

import ch.qos.logback.classic.Level;
import cn.fancraft.lobby.api.ModuleSpec;
import cn.fancraft.lobby.api.PlayerStore;
import cn.fancraft.lobby.engine.HubPlan;
import cn.fancraft.lobby.kernel.*;
import cn.fancraft.lobby.services.Settings;
import cn.fancraft.lobby.services.ProcessMetrics;
import cn.fancraft.lobby.services.TickWindow;
import cn.fancraft.lobby.services.SqliteStore;
import net.minestom.server.Auth;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.Command;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.entity.GameMode;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventListener;
import net.minestom.server.event.player.*;
import net.minestom.server.event.server.ServerTickMonitorEvent;
import net.minestom.server.event.entity.*;
import net.minestom.server.event.item.*;
import net.minestom.server.event.inventory.*;
import net.minestom.server.event.instance.InstanceChunkLoadEvent;
import net.minestom.server.network.packet.client.play.*;
import net.minestom.server.network.packet.server.play.TeamsPacket;
import net.minestom.server.timer.TaskSchedule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

final class Lobby implements AutoCloseable {
    static final Logger CONTROL=LoggerFactory.getLogger("cn.fancraft.control");
    private static final Logger AUDIT=LoggerFactory.getLogger("cn.fancraft.audit");
    private final java.util.concurrent.atomic.AtomicBoolean inspecting=new java.util.concurrent.atomic.AtomicBoolean();
    private ConfigFiles previous;
    private DatabaseFiles databases;
    private String lastRejection="none";
    private LobbyWorld world;
    private long rescues;
    private static final Set<String> OPTIONAL=Set.of("welcome","monitor","status");
    private record Arrived(Player player,PlayerStore.Profile profile) {}
    private record Query(Player player) {}

    private final Path root,marker;
    private final boolean local,safe;
    private final Settings.Boot boot;
    private final ResourceScope resources=new ResourceScope();
    private final EventBus bus=new EventBus();
    private final Modules modules;
    private volatile Settings config;
    private volatile boolean ready,maintenance;
    private boolean closed;
    private SqliteStore store;
    private Gameplay gameplay;
    private volatile ConfigFiles active;
    private final java.util.concurrent.atomic.AtomicBoolean editing=new java.util.concurrent.atomic.AtomicBoolean();
    private long generation=1,rejected;
    private Sessions<Player> sessions;
    private volatile double tickMillis=Double.NaN;
    private volatile double tps=Double.NaN;
    private final TickWindow ticks=new TickWindow();

    Lobby(Path root,Settings settings,boolean local,boolean safe) {
        this.root=root;
        this.config=settings;
        this.boot=settings.boot();
        this.local=local;
        this.safe=safe;
        marker=root.resolve(local?"data/local.running":"data/running");
        modules=new Modules(bus,boot.failureLimit());
    }

    private void apply(Settings settings) {
        ((ch.qos.logback.classic.Logger)LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME))
                .setLevel(Level.valueOf(settings.level()));
        config=settings;
    }

    synchronized void start(String secret) throws IOException {
        if (closed) throw new IllegalStateException("正在关闭");
        long start=System.nanoTime();
        apply(config);
        System.setProperty("minestom.shutdown-on-signal","false");
        System.setProperty("minestom.chunk-view-distance",String.valueOf(boot.view()));
        System.setProperty("minestom.entity-view-distance",String.valueOf(boot.entityView()));
        var server=MinecraftServer.init(local?new Auth.Offline():new Auth.Velocity(secret));
        resources.own("platform",MinecraftServer::stopCleanly);
        active=safe?null:ConfigFiles.capture(root);
        if (!safe && !Settings.read(active.files()).equals(config)) throw new IOException("启动期间配置发生变化，请重试");
        var plan=safe?null:Gameplay.read(active.files());
        databases=new DatabaseFiles(root,local);
        databases.ready();
        boolean recovery=Files.exists(marker);
        Files.writeString(marker,ProcessHandle.current().pid()+"\n");
        if (recovery) CONTROL.warn("RECOVERY 上次未正常关闭，执行 SQLite quick_check");
        Path file=root.resolve(local?"data/local-test.db":"data/fancraft.db");
        if (recovery && !Files.isRegularFile(file))
            throw new IllegalStateException("异常退出后找不到原数据库，请检查 "+file);
        store=new SqliteStore(file,boot.queue(),boot.shutdown(),recovery);
        resources.own("storage",store::close);
        if (recovery) CONTROL.info("RECOVERY OK");
        sessions=new Sessions<>(store,boot.capacity(),System::nanoTime);
        var terrain=safe?new HubPlan.World("generated",new HubPlan.Point(8.5,65,8.5,0,0),
                List.of(),48,0,140,36,1,15,6000):plan.hub().world();
        world=new LobbyWorld(root,terrain);
        if (!safe) gameplay=new Gameplay(store,sessions,local,config,plan,world,() -> tps,() -> CONTROL.info("DIAGNOSTICS {}",diagnostics()));
        MinecraftServer.setBrandName("FanCraftLobby");
        resources.own("modules",modules::close);
        registerModules(safe?null:plan.hub());
        modules.start(safe?OPTIONAL:boot.disabled());
        if (!safe) {
            gameplay.community.start();
            gameplay.extensions.start(root,boot.extensions());
        }
        server.start("127.0.0.1",boot.port());
        ready=true;
        if (!safe) synchronized (gameplay) {
            gameplay.extensions.emit(cn.fancraft.lobby.api.FCLExtension.EventType.READY,null,Set.of());
        }
        if (!safe && !local && System.getenv("FCL_CONTROL_URI")!=null)
            gameplay.network.start(() -> !ready || maintenance || !store.healthy());
        CONTROL.info("READY FanCraftLobby 0.18.0 Dev id={} auth={} safe={} 127.0.0.1:{} protocol={} java={} startupMs={} {}",
                boot.id(),local?"LOCAL-TEST":"VELOCITY",safe,boot.port(),MinecraftServer.PROTOCOL_VERSION,
                Runtime.version(),(System.nanoTime()-start)/1_000_000,diagnostics());
    }

    private static <T extends Event> void listen(Modules.Context owner,Class<T> type,Consumer<T> action) {
        var handler=MinecraftServer.getGlobalEventHandler();
        var listener=EventListener.of(type,action);
        handler.addListener(listener);
        owner.own("listener",() -> handler.removeListener(listener));
    }

    private net.minestom.server.coordinate.Pos rescue(Player player,double y) {
        if (!safe && y>world.settings.rescue() && gameplay.nav.plan.boundary().equals("stop")
                && !world.outside(player.getPosition())) return player.getPosition();
        return world.spawn;
    }

    private void registerModules(HubPlan hub) {
        var rules=safe?new HubPlan.Protection("ADVENTURE",false,false):hub.protection();
        modules.register(new ModuleSpec("world",Set.of(),Set.of(),true),ctx -> {
            listen(ctx,net.minestom.server.event.server.ServerListPingEvent.class,e ->
                e.setStatus(net.minestom.server.ping.Status.builder(e.getStatus())
                        .playerInfo(sessions.online(),boot.capacity()).build()));
            listen(ctx,InstanceChunkLoadEvent.class,e -> {
                if (e.getInstance()==world.instance) e.getChunk().setReadOnly(true);
            });
            world.prepare();
            var sweep=MinecraftServer.getSchedulerManager().scheduleTask(world::reap,TaskSchedule.seconds(2),TaskSchedule.seconds(2));
            ctx.own("task",sweep::cancel);
            listen(ctx,AsyncPlayerConfigurationEvent.class,event -> {
                Player p=event.getPlayer();
                if (!ready || maintenance || !store.healthy() || !sessions.reserve(p.getUuid(),p)) {
                    p.kick(config.messages().maintenance());
                    return;
                }
                if (!p.isOnline()) { sessions.leave(p.getUuid(),p); return; }
                event.setSpawningInstance(world.instance);
                p.setGameMode(GameMode.valueOf(rules.mode()));
                p.setRespawnPoint(safe || Set.of("random","legacy").contains(gameplay.nav.plan.arrival().mode())?world.arrival():world.spawn);
                p.setCanPickupItem(false);
            });
            listen(ctx,PlayerMoveEvent.class,event -> {
                if (world.outside(event.getNewPosition())) {
                    event.setNewPosition(rescue(event.getPlayer(),event.getNewPosition().y()));
                    rescues++;
                }
            });
        });
        modules.register(new ModuleSpec("protection",Set.of("world"),Set.of(),true),ctx -> {
            listen(ctx,PlayerBlockBreakEvent.class,e -> e.setCancelled(true));
            listen(ctx,PlayerBlockPlaceEvent.class,e -> e.setCancelled(true));
            listen(ctx,EntityDamageEvent.class,e -> e.setCancelled(true));
            listen(ctx,ItemDropEvent.class,e -> e.setCancelled(true));
            listen(ctx,PickupItemEvent.class,e -> e.setCancelled(true));
            listen(ctx,CreativeInventoryActionEvent.class,e -> e.setCancelled(true));
            listen(ctx,PlayerSwapItemEvent.class,e -> e.setCancelled(true));
            listen(ctx,InventoryPreClickEvent.class,e -> e.setCancelled(true));
            listen(ctx,PlayerPacketEvent.class,e -> {
                var packet=e.getPacket();
                // 未加载的目的区块会被平台在 PlayerMoveEvent 前拦截，越界救援须先处理。
                net.minestom.server.coordinate.Point point=switch (packet) {
                    case ClientPlayerPositionPacket movement -> movement.position();
                    case ClientPlayerPositionAndRotationPacket movement -> movement.position();
                    default -> null;
                };
                if (point!=null && (point.y()<=world.settings.rescue() ||
                        !world.settings.inside(point.x(),point.y(),point.z()))) {
                    e.setCancelled(true);
                    var p=e.getPlayer();
                    if (p.getInstance()==world.instance && p.getLastSentTeleportId()==p.getLastReceivedTeleportId()) {
                        p.teleport(rescue(p,point.y()));
                        rescues++;
                    }
                    return;
                }
                if (!safe && packet instanceof ClientPlayerAbilitiesPacket ability) {
                    synchronized (gameplay) {
                        var user=gameplay.current(e.getPlayer());
                        if (user==null || user.travel.interceptFlight((ability.flags()&2)!=0)) e.setCancelled(true);
                    }
                } else if (packet instanceof ClientNameItemPacket || packet instanceof ClientEditBookPacket
                        || packet instanceof ClientUpdateSignPacket
                        || packet instanceof net.minestom.server.network.packet.client.common.ClientCustomClickActionPacket custom
                        && custom.key().asString().startsWith("fcl:form/")) {
                    e.setCancelled(true);
                    if (!safe) gameplay.input(e.getPlayer(),packet);
                } else if (packet instanceof ClientClickWindowPacket click) {
                    e.setCancelled(true);
                    if (!safe) gameplay.click(e.getPlayer(),click);
                } else if (packet instanceof ClientPickItemFromBlockPacket || packet instanceof ClientPickItemFromEntityPacket) {
                    e.setCancelled(true);
                }
            });
            var teams=MinecraftServer.getTeamManager();
            var team=teams.createTeam("fcl-lobby");
            team.updateCollisionRule(rules.collision()?TeamsPacket.CollisionRule.ALWAYS:TeamsPacket.CollisionRule.NEVER);
            ctx.own("team",() -> teams.deleteTeam(team));
            listen(ctx,PlayerSpawnEvent.class,e -> {
                Player p=e.getPlayer();
                p.setTeam(team);
                p.setAllowFlying(p.getGameMode()==GameMode.SPECTATOR || rules.flight() && !safe && gameplay.nav.plan.movement().flightPermission()==null);
                p.setFood(rules.food());
                p.setFoodSaturation(rules.food());
                p.setHealth(rules.health());
                p.setLevel(rules.level());
                p.setExp(0);
                if (rules.extinguish()) p.setFireTicks(0);
            });
            listen(ctx,PlayerDisconnectEvent.class,e -> e.getPlayer().setTeam(null));
        });
        modules.register(new ModuleSpec("sessions",Set.of("world","protection"),Set.of(),true),ctx -> {
            ctx.own("sessions",sessions::close);
            if (!safe) {
                ctx.own("engine",gameplay::close);
            }
            listen(ctx,PlayerDisconnectEvent.class,event -> {
                Player p=event.getPlayer();
                sessions.leave(p.getUuid(),p);
                if (!safe) gameplay.leave(p);
            });
            listen(ctx,PlayerSpawnEvent.class,event -> {
                if (!event.isFirstSpawn()) return;
                Player p=event.getPlayer();
                UUID id=p.getUuid();
                var arrival=sessions.spawn(id,p,p.getUsername());
                if (safe) {
                    arrival.exceptionally(error -> {
                        CONTROL.error("入厅失败",error);
                        p.scheduleNextTick(ignored -> p.kick(config.messages().maintenance()));
                        return null;
                    });
                    return;
                }
                arrival.thenCompose(profile -> store.variables(id,System.currentTimeMillis())
                        .thenApply(data -> Map.entry(profile,data))).whenComplete((loaded,error) -> {
                    if (error!=null) CONTROL.error("入厅写入失败 {}",id,error);
                    if (!sessions.current(id,p)) return;
                    p.scheduleNextTick(ignored -> {
                        if (!ready || !sessions.current(id,p) || !p.isOnline()) return;
                        if (error==null) {
                            gameplay.enter(p,loaded.getKey(),loaded.getValue());
                            bus.publish(new Arrived(p,loaded.getKey()));
                        }
                        else p.kick(config.messages().maintenance());
                    });
                });
            });
            var period=TaskSchedule.seconds(boot.checkpoint());
            var task=MinecraftServer.getSchedulerManager().scheduleTask(sessions::checkpoint,period,period);
            ctx.own("task",task::cancel);
            var cmd=new Command("fcl","fancraftlobby");
            net.minestom.server.command.builder.CommandExecutor query=(sender,context) -> {
                if (sender instanceof Player p) bus.publish(new Query(p));
            };
            cmd.setDefaultExecutor(query);
            cmd.addSyntax(query,net.minestom.server.command.builder.arguments.ArgumentType.Literal("status"));
            if (!safe) cmd.addSyntax((sender,context) -> {
                if (sender instanceof Player p) gameplay.demo(p);
            },net.minestom.server.command.builder.arguments.ArgumentType.Literal("demo"));
            if (!safe) {
                for (String operation:List.of("health","check","diff","extensions")) {
                    cmd.addSyntax((sender,context)->{
                        if (sender instanceof Player player) inspect(player,operation);
                    },net.minestom.server.command.builder.arguments.ArgumentType.Literal("ops"),
                            net.minestom.server.command.builder.arguments.ArgumentType.Literal(operation));
                }
                var args=net.minestom.server.command.builder.arguments.ArgumentType.StringArray("edit");
                cmd.addSyntax((sender,context)->{
                    if (sender instanceof Player player) edit(player,"npc",String.join(" ",context.get(args)));
                },net.minestom.server.command.builder.arguments.ArgumentType.Literal("npc"),args);
            }
            if (!safe) {
                for (String name:List.of("region","world")) {
                    var arg=net.minestom.server.command.builder.arguments.ArgumentType.StringArray("operation");
                    cmd.addSyntax((sender,context)->{
                        synchronized (gameplay) {
                            if (!(sender instanceof Player player) || gameplay.current(player)==null) return;
                            String op=String.join(" ",context.get(arg));
                            var state=gameplay.current(player).travel;
                            if (name.equals("region") && (op.equals("pos1") || op.startsWith("create ") || op.startsWith("delete "))) {
                                if (!editor(player,"region")) { player.sendMessage("没有权限。");return; }
                                if (op.equals("pos1")) {
                                    state.selection=player.getPosition();
                                    player.sendMessage("已记录第一点，前往对角后使用 /fcl region create <id>。");
                                } else edit(player,"region",op);
                            } else if (gameplay.permitted(player,"fcl."+name+".inspect")) state.command(name,op);
                            else player.sendMessage("没有权限。");
                        }
                    },net.minestom.server.command.builder.arguments.ArgumentType.Literal(name),arg);
                }
                for (String name:List.of("setwarp","delwarp")) {
                    var handle=gameplay.community.register(name,List.of(),"fcl.warp.edit",false,
                            (p,arg)->edit(p,"travel",name+" "+arg));
                    ctx.own("command",()->MinecraftServer.getCommandManager().unregister(handle));
                }
            }
            var commands=MinecraftServer.getCommandManager();
            commands.register(cmd);
            ctx.own("command",() -> commands.unregister(cmd));
        });
        if (!safe) registerScene(hub);
        modules.register(new ModuleSpec("welcome",Set.of("sessions"),Set.of(),false),ctx -> {
            ctx.own("actions",gameplay::stopWelcome);
            ctx.on(Arrived.class,e -> gameplay.welcome(e.player()));
        });
        modules.register(new ModuleSpec("monitor",Set.of(),Set.of(),false),ctx -> {
            ticks.reset();
            ctx.own("statistics",() -> { ticks.reset(); tickMillis=Double.NaN; tps=Double.NaN; });
            if (!safe) {
                var sampling=new java.util.concurrent.atomic.AtomicBoolean();
                var pressure=gameplay.pressure;
                var task=MinecraftServer.getSchedulerManager().scheduleTask(()->{
                    if (!sampling.compareAndSet(false,true)) return;
                    Thread.startVirtualThread(()->{
                        try {
                            long rss=ProcessMetrics.residentBytes();
                            if (pressure.sample(rss,tps,tickMillis,store.queued(),boot.queue()))
                                CONTROL.warn("PRESSURE level={} residentBytes={} tps={} tickMs={} queue={}",
                                        pressure.level(),rss,tps,tickMillis,store.queued());
                        } finally { sampling.set(false); }
                    });
                },TaskSchedule.seconds(5),TaskSchedule.seconds(5));
                ctx.own("pressure",task::cancel);
            }
            var window=new Object() {
                long start;
                int count;
                void sample() {
                    long now=System.nanoTime();
                    if (start==0) start=now;
                    else if (++count==20) {
                        tps=Math.min(20.0,Math.round(20_000_000_000.0/(now-start)*100)/100.0);
                        count=0;
                        start=now;
                    }
                }
            };
            ctx.on(ServerTickMonitorEvent.class,e -> {
                tickMillis=e.getTickMonitor().getTickTime();
                ticks.add(tickMillis);
                window.sample();
            });
            listen(ctx,ServerTickMonitorEvent.class,bus::publish);
        });
        modules.register(new ModuleSpec("status",Set.of("monitor","sessions"),Set.of("welcome"),false),ctx ->
            ctx.on(Query.class,e -> {
                var settings=config;
                boolean allowed=gameplay!=null?gameplay.permitted(e.player(),"fcl.status"):
                        settings.permissions().access(e.player().getUuid(),local,Set.of()).allowed("fcl.status");
                e.player().sendMessage(allowed?"FanCraftLobby "+sessions.online()+"/"+boot.capacity()+
                        " tick="+tickMillis+"ms":settings.messages().denied());
            }));
    }

    private void command(Modules.Context ctx,String name) {
        var cmd=new Command(name);
        cmd.setDefaultExecutor((sender,context) -> {
            if (sender instanceof Player player) gameplay.command(player,name);
        });
        var commands=MinecraftServer.getCommandManager();
        commands.register(cmd);
        ctx.own("command",() -> commands.unregister(cmd));
    }

    private void registerScene(HubPlan hub) {
        modules.register(new ModuleSpec("community",Set.of("sessions"),Set.of(),true),ctx -> {
            listen(ctx,PlayerChatEvent.class,e -> {
                synchronized (gameplay) { if (!e.isCancelled()) gameplay.community.chat(e); }
            });
            listen(ctx,PlayerCommandEvent.class,e -> {
                synchronized (gameplay) { gameplay.community.guard(e); }
            });
            listen(ctx,PlayerMoveEvent.class,e -> {
                if (e.getNewPosition().distanceSquared(e.getPlayer().getPosition())>.0001)
                    synchronized (gameplay) {
                        var user=gameplay.current(e.getPlayer());
                        if (user!=null && !user.travel.move(e.getNewPosition())) { e.setCancelled(true);return; }
                        gameplay.community.move(e.getPlayer());
                    }
            });
            listen(ctx,PlayerInputEvent.class,e -> {
                if (!e.hasPressedShiftKey()) return;
                synchronized (gameplay) { gameplay.extensions.each(ext -> ext.shift(e.getPlayer())); }
            });
            listen(ctx,EntityTeleportEvent.class,e -> {
                if (e.getEntity() instanceof Player p) synchronized (gameplay) {
                    gameplay.community.move(p);
                    var user=gameplay.current(p);
                    if (user!=null) user.travel.cancel();
                    gameplay.extensions.each(ext -> ext.reset(p));
                }
            });
        });
        modules.register(new ModuleSpec("spawn",Set.of("sessions"),Set.of(),true),ctx -> command(ctx,"spawn"));
        modules.register(new ModuleSpec("visibility",Set.of("sessions"),Set.of(),true),ctx -> {
            for (String name:List.of("visibility","hide","show")) command(ctx,name);
        });
        modules.register(new ModuleSpec("menu",Set.of("sessions"),Set.of(),true),ctx -> {
            command(ctx,"menu");
            listen(ctx,PlayerChangeHeldSlotEvent.class,e -> {
                if (!safe && !e.isCancelled()) gameplay.held(e.getPlayer(),e.getNewSlot());
            });
            listen(ctx,InventoryCloseEvent.class,e -> gameplay.release(e.getPlayer(),e.getInventory()));
            var screens=MinecraftServer.getSchedulerManager().scheduleTask(ticks.measure(TickWindow.Stage.DISPLAY,gameplay::displayPulse),TaskSchedule.tick(2),TaskSchedule.tick(2));
            ctx.own("displays",screens::cancel);
            var task=MinecraftServer.getSchedulerManager().scheduleTask(ticks.measure(TickWindow.Stage.SECOND,gameplay::tick),TaskSchedule.seconds(1),TaskSchedule.seconds(1));
            ctx.own("task",task::cancel);
        });
        modules.register(new ModuleSpec("hotbar",Set.of("menu"),Set.of(),true),ctx -> {
            listen(ctx,PlayerHandAnimationEvent.class,e -> gameplay.swing(e.getPlayer(),e.getHand()));
            listen(ctx,PlayerUseItemEvent.class,e -> {
                if (gameplay.use(e.getPlayer(),e.getHand())) e.setCancelled(true);
            });
            listen(ctx,PlayerBlockInteractEvent.class,e -> {
                synchronized (gameplay) {
                    var p=e.getPlayer();
                    if (!gameplay.use(p,e.getHand()) && e.getHand()==PlayerHand.MAIN && gameplay.current(p)!=null
                            && gameplay.current(p).travel.flag("blocks") && p.getOpenInventory()==null && p.getPosition().distance(e.getBlockPosition())<5)
                        gameplay.extensions.each(ext -> ext.block(p,e.getBlockPosition()));
                }
                e.setCancelled(true);
                e.setBlockingItemUse(true);
            });
        });
        modules.register(new ModuleSpec("npc",Set.of("menu"),Set.of(),true),ctx -> {
            ctx.own("scene",gameplay.scene::close);
            gameplay.scene.replace(hub,()->{});
            var pulse=MinecraftServer.getSchedulerManager().scheduleTask(ticks.measure(TickWindow.Stage.NPC_AND_INPUT,gameplay::pulse),TaskSchedule.tick(2),TaskSchedule.tick(2));
            ctx.own("pulse",pulse::cancel);
            listen(ctx,PlayerEntityInteractEvent.class,e -> {
                Player p=e.getPlayer();
                if (e.getTarget() instanceof Player other) {
                    synchronized (gameplay) {
                        if (e.getHand()==PlayerHand.MAIN && p.getOpenInventory()==null &&
                                gameplay.current(p)!=null && gameplay.current(other)!=null &&
                                gameplay.current(p).travel.flag("players") && gameplay.current(other).travel.flag("players"))
                            gameplay.extensions.each(ext -> ext.target(p,other));
                    }
                } else gameplay.npc(p,e.getTarget(),true,e.getHand());
            });
            listen(ctx,EntityAttackEvent.class,e -> {
                if (e.getEntity() instanceof Player p) gameplay.npc(p,e.getTarget(),false,PlayerHand.MAIN);
            });
        });
        modules.register(new ModuleSpec("hologram",Set.of("npc"),Set.of(),true),ctx -> {
            var task=MinecraftServer.getSchedulerManager().scheduleTask(ticks.measure(TickWindow.Stage.HOLOGRAM,gameplay::labels),TaskSchedule.tick(1),TaskSchedule.tick(2));
            ctx.own("task",task::cancel);
        });
    }

    private boolean inspector(Player p) {
        synchronized (gameplay) { return gameplay.current(p)!=null && gameplay.permitted(p,"fcl.ops.inspect"); }
    }
    private void inspect(Player p,String op) {
        if (!inspector(p)) {
            p.sendMessage(config.messages().denied());
            AUDIT.info("actor={} op={} result=denied",p.getUuid(),op);
            return;
        }
        if (!inspecting.compareAndSet(false,true)) { p.sendMessage("诊断进行中。");return; }
        Thread.startVirtualThread(()->{
            try {
                synchronized (this) {
                    if (closed || !inspector(p)) return;
                    String result;
                    try {
                        result=switch(op) {
                            case "health" -> health();
                            case "extensions" -> extensionInfo();
                            default -> configure(new String[]{"fcl","config",op},op);
                        };
                        AUDIT.info("actor={} op={} result=ok",p.getUuid(),op);
                    } catch (IOException | RuntimeException failure) {
                        CONTROL.warn("CHECK REJECTED {}",publicError(failure));
                        AUDIT.warn("actor={} op={} result=failed",p.getUuid(),op);
                        result="检查失败，请查看控制台。";
                    }
                    if (inspector(p)) p.sendMessage(result.substring(0,Math.min(result.length(),1024)));
                }
            } finally { inspecting.set(false); }
        });
    }
    private String extensionInfo() {
        if (safe) return "EXTENSIONS safe";
        synchronized (gameplay) { return gameplay.extensions.describe(); }
    }
    private String health() {
        var reasons=new ArrayList<String>();
        if (maintenance) reasons.add("maintenance");
        if (safe) reasons.add("safe");
        if (!store.healthy()) reasons.add("storage");
        if (store.queued()*4>=boot.queue()*3) reasons.add("queue");
        if (!safe && gameplay.pressure.level()>0) reasons.add("pressure");
        if (!safe && !local && System.getenv("FCL_CONTROL_URI")!=null && gameplay.network.generation()==null)
            reasons.add("control");
        var summary=ticks.summary();
        if (summary.overloaded()) reasons.add("p99");
        if (Double.isFinite(tps) && tps<19) reasons.add("tps");
        return "HEALTH "+(reasons.isEmpty()?"OK":"WARN")+" reasons="+reasons+" online="+sessions.online()+
                "/"+boot.capacity()+" tps="+(Double.isFinite(tps)?tps:"n/a")+" residentMiB="+resident()+
                " queue="+store.queued()+"/"+boot.queue()+" generation="+generation+" rejected="+rejected+" "+store.metrics()+" "+summary;
    }
    private static String resident() {
        long bytes=ProcessMetrics.residentBytes();
        return bytes<0?"n/a":Long.toString(bytes>>20);
    }
    private String diagnostics() {
        return "ready="+(ready && !maintenance && store.healthy())+" maintenance="+maintenance+
                " online="+sessions.online()+" reserved="+sessions.reserved()+" queue="+store.queued()+
                " generation="+generation+" rejected="+rejected+" dbHealthy="+store.healthy()+" "+(safe?"engine=off":gameplay.diagnostics())+" "+ProcessMetrics.snapshot()+
                world.decorations.summary()+" rescues="+rescues+" unloaded="+world.unloaded()+
                " tickMs="+(Double.isFinite(tickMillis)?tickMillis:"n/a")+" listeners="+bus.size()+
                " entities="+MinecraftServer.getInstanceManager().getInstances().stream()
                    .mapToInt(i -> i.getEntities().size()).sum()+
                " chunks="+MinecraftServer.getInstanceManager().getInstances().stream()
                    .mapToInt(i -> i.getChunks().size()).sum();
    }

    private Path exportDiagnostics() throws IOException {
        Path reports=Files.createDirectories(ConfigFiles.path(root,"logs/reports"));
        Path file=Files.createTempFile(reports,"diagnostics-",".txt");
        var report=new StringBuilder("FanCraftLobby 0.18.0 Dev / API 0.17 / schema 1\n");
        report.append("server=").append(boot.id()).append(" local=").append(local)
                .append(" safe=").append(safe).append(" java=").append(Runtime.version())
                .append(" protocol=").append(MinecraftServer.PROTOCOL_VERSION)
                .append(" minestom=").append(net.minestom.server.Git.version()).append('\n');
        report.append(diagnostics()).append('\n');
        report.append(ticks.phases()).append('\n');
        report.append(health()).append('\n').append(extensionInfo()).append('\n');
        report.append("lastRejection=").append(lastRejection).append(" rollback=").append(previous!=null).append('\n');
        if (!safe) try {
            var disk=ConfigFiles.capture(root);
            report.append("drift=").append(active.differences(disk)).append('\n');
            disk.validate();
            report.append("config=valid\n");
        } catch (IOException | RuntimeException invalid) { report.append("config=invalid\n"); }
        report.append("freeMiB=").append(Files.getFileStore(root).getUsableSpace()>>20).append('\n');
        for (var status:modules.status()) report.append(status).append('\n');
        Files.writeString(file,report);
        return root.relativize(file);
    }

    private boolean editor(Player p,String scope) {
        synchronized (gameplay) {return gameplay.current(p)!=null && gameplay.permitted(p,scope.equals("travel")?"fcl.warp.edit":"fcl."+scope+".edit");}
    }
    private void edit(Player p,String scope,String command) {
        if (!editor(p,scope)) { AUDIT.info("actor={} op={} result=denied",p.getUuid(),scope);p.sendMessage("没有权限。");return; }
        net.minestom.server.coordinate.Pos first;
        synchronized (gameplay) {
            var current=gameplay.current(p);
            if (current==null) return;
            if (scope.equals("travel") && command.startsWith("setwarp ") && !current.travel.canLand(p.getPosition())) {
                p.sendMessage("请站在安全地面上，并避开传送门。");
                return;
            }
            first=current.travel.selection;
        }
        if (!editing.compareAndSet(false,true)) { p.sendMessage("正在编辑，请稍后重试。");return; }
        var at=p.getPosition();
        Thread.startVirtualThread(()->{
            try {
                synchronized (this) {
                    if (closed || !editor(p,scope)) return;
                    if (scope.equals("npc") && command.equals("list")) {
                        p.sendMessage(String.join(", ",new java.util.TreeSet<>(active.validate().content().hub().npcs().keySet())));
                        return;
                    }
                    var disk=ConfigFiles.capture(root);
                    if (!active.equals(disk)) throw new IllegalArgumentException("磁盘配置尚未发布，请先检查并重载");
                    var next=switch(scope) {
                        case "travel" -> NpcEditor.warp(disk,command,at);
                        case "region" -> NpcEditor.region(disk,command,first,at);
                        default -> NpcEditor.change(disk,command,at);
                    };
                    var parsed=next.validate();
                    if (!editor(p,scope)) return;
                    String id=disk.install(root,next);
                    if (id.equals("unchanged")) {p.sendMessage("配置未变化");return;}
                    try { publish(next,parsed,scope,p); }
                    catch (RuntimeException error) {
                        if (ConfigFiles.capture(root).equals(next)) next.install(root,disk);
                        CONTROL.warn("配置 edit rollback previous={}",id);
                        throw error;
                    }
                    AUDIT.info("actor={} op={} result=ok generation={}",p.getUuid(),scope,generation);
                    CONTROL.info((scope.equals("travel")?"WARP":scope.toUpperCase(java.util.Locale.ROOT))+" EDIT actor={} op={} previous={} generation={}",p.getUuid(),command.split(" ")[0],id,generation);
                    p.sendMessage((scope.equals("npc")?"NPC":scope)+" 已更新，备份 "+id);
                }
            } catch (RuntimeException | IOException ex) {
                AUDIT.warn("actor={} op={} result=failed",p.getUuid(),scope);
                CONTROL.warn((scope.equals("travel")?"WARP":scope.toUpperCase(java.util.Locale.ROOT))+" EDIT REJECTED actor={} error={}",p.getUuid(),publicError(ex));
                if (p.isOnline()) p.sendMessage("编辑失败 "+publicError(ex));
            } finally {editing.set(false);}
        });
    }

    synchronized void command(String line) throws IOException {
        if (closed || line.isBlank()) return;
        var parts=line.toLowerCase(Locale.ROOT).replaceFirst("^/","").split("\\s+");
        String cmd=String.join(" ",parts);
        if (cmd.startsWith("fcl db ")) {
            String op=Set.of("check","list","backup","verify").contains(parts[2])?parts[2]:"unknown";
            try {
                if (op.equals("verify") && parts.length==4) CONTROL.info("DB VERIFIED {}",databases.verifyBackup(parts[3]));
                else if (parts.length!=3) throw new IllegalArgumentException("检查数据库命令参数");
                else switch(op) {
                    case "backup" -> {
                        sessions.checkpoint();
                        store.flush().orTimeout(10,TimeUnit.SECONDS).join();
                        CONTROL.info("DB BACKUP id={}",databases.backup());
                    }
                    case "list" -> CONTROL.info("DB LIST {}",databases.list());
                    case "check" -> CONTROL.info("DB OK {}",databases.check());
                    default -> throw new IllegalArgumentException("fcl db check|backup|list|verify <id>");
                }
                AUDIT.info("actor=console op=db-{} result=ok",op);
            } catch (Exception failure) {
                AUDIT.warn("actor=console op=db-{} result=failed",op);
                CONTROL.warn("DB REJECTED {}",publicError(failure));
            }
            return;
        }
        if (cmd.equals("fcl reload") || cmd.startsWith("fcl reload ") || cmd.startsWith("fcl config ")) {
            long start=System.nanoTime();
            String op=parts[1].equals("reload")?"reload":Set.of("backup","restore","migrate","check","diff","plan","repair").contains(parts[2])?parts[2]:"unknown";
            try {
                String result=configure(parts,op);
                AUDIT.info("actor=console op={} result=ok generation={}",op,generation);
                CONTROL.info("{} actor=console op={} generation={} ms={}",result,op,generation,(System.nanoTime()-start)/1_000_000);
            } catch (IOException | RuntimeException e) {
                rejected++;
                lastRejection=op+"/"+e.getClass().getSimpleName();
                AUDIT.warn("actor=console op={} result=failed generation={}",op,generation);
                CONTROL.warn("REJECTED {} actor=console op={} generation={} ms={}",publicError(e),op,generation,(System.nanoTime()-start)/1_000_000);
            }
            return;
        }
        if (cmd.startsWith("fcl announce ") && parts.length==3 && !safe) {
            if (!parts[2].matches("[a-z][a-z0-9_-]{0,31}")) throw new IllegalArgumentException("公告 ID 无效");
            MinecraftServer.getSchedulerManager().scheduleNextTick(()->{
                synchronized (gameplay) {
                    if (!closed) CONTROL.info("ANNOUNCE {} id={}",gameplay.announce(parts[2])?"OK":"UNKNOWN",parts[2]);
                }
            });
            return;
        }
        switch (cmd) {
            case "fcl timings" -> CONTROL.info("TIMINGS {} {}",ticks.summary(),ticks.phases());
            case "fcl health" -> CONTROL.info("{}",health());
            case "fcl extensions" -> CONTROL.info("{}",extensionInfo());
            case "fcl sample" -> CONTROL.info("SAMPLE {} {} {}",ticks.drain(),ProcessMetrics.extended(),diagnostics());
            case "fcl diagnostics" -> CONTROL.info("DIAGNOSTICS {}",diagnostics());
            case "fcl diagnostics export" -> {
                var file=exportDiagnostics();
                CONTROL.info("REPORT {}",file);
                AUDIT.info("actor=console op=diagnostics-export result=ok");
            }
            case "fcl modules","fcl module status" -> modules.status().forEach(s -> CONTROL.info("{}",s));
            case "fcl maintenance on","fcl maintenance off" -> {
                maintenance=parts[2].equals("on");
                AUDIT.info("actor=console op=maintenance enabled={}",maintenance);
                CONTROL.info("maintenance={}",maintenance);
            }
            default -> {
                if (parts.length==4 && cmd.startsWith("fcl module ")) {
                    try { module(parts[2],parts[3]); AUDIT.info("actor=console op=module action={} id={} result=ok",parts[2],parts[3]); }
                    catch (RuntimeException error) { AUDIT.warn("actor=console op=module result=failed");throw error; }
                }
                else if (parts.length==3 && cmd.startsWith("fcl profile ")) {
                    var id=UUID.fromString(parts[2]);
                    CONTROL.info("PROFILE {}",store.lookup(id).orTimeout(3,TimeUnit.SECONDS).join());
                    AUDIT.info("actor=console op=profile-read result=ok");
                } else CONTROL.info("stop | fcl timings | fcl health | fcl extensions | fcl db check/backup/list/verify | fcl announce <id> | fcl sample | fcl diagnostics | modules | module info/enable/disable/reload <id> | config check/diff/plan/repair/backup/migrate/restore <id> <scope> | reload [changed|rollback|scope] | maintenance on/off | profile <uuid>");
            }
        }
    }

    static String publicError(Throwable error) {
        if (!(error instanceof IllegalArgumentException || error instanceof IllegalStateException || error instanceof IOException))
            return "操作失败 "+error.getClass().getSimpleName();
        String message=Objects.toString(error.getMessage(),"操作失败").replaceAll("[\\p{Cntrl}]"," ");
        if (message.matches("缺少 Velocity 密钥环境变量 [A-Z][A-Z0-9_]{0,63}")) return message;
        if (message.matches("(?i).*(token|password|secret|authorization|bearer|textures|signature).*")) return "敏感配置无效，请检查配置";
        return message.substring(0,Math.min(240,message.length()));
    }
    private String configure(String[] parts,String op) throws IOException {
        if (op.equals("reload") && parts.length==3 && parts[2].equals("rollback")) {
            var target=previous;
            if (safe || target==null) throw new IllegalStateException("没有可回退的上一版");
            return publish(target,target.validate(),"rollback",null)+" memory-only";
        }
        var disk=ConfigFiles.capture(root);
        if (op.equals("restore") && parts.length==5)
            return "RESTORE OK previous="+disk.restore(root,parts[3],parts[4])+" scope="+parts[4]+" disk-only";
        if (parts.length==3) switch (op) {
            case "plan" -> { return "PLAN changes="+disk.differences(disk.complete()); }
            case "repair" -> { return "REPAIR OK previous="+disk.install(root,disk.complete())+" disk-only"; }
            case "backup" -> { disk.validate(); return "BACKUP OK id="+disk.backup(root); }
            case "migrate" -> { return "MIGRATE OK previous="+disk.migrate(root)+" disk-only"; }
            case "check" -> { disk.validate(); return "CONFIG OK"; }
            case "diff" -> {
                if (safe) throw new IllegalStateException("安全模式无活动配置");
                var next=disk.validate();
                return "DIFF changed="+active.changes(disk)+" restart="+
                        (!boot.equals(next.settings().boot()) || gameplay.restartRequired(next.content()))+" files="+active.differences(disk);
            }
            default -> { }
        }
        if (!op.equals("reload") || parts.length>3 && !(parts.length==4 && parts[2].equals("menu"))) throw new IllegalArgumentException("无效配置操作，恢复需要备份 ID 和范围");
        if (safe) throw new IllegalStateException("安全模式仅允许配置检查与修复");
        var scope=parts.length==2?"all":parts[2];
        var candidate=scope.equals("changed")?disk:active.select(disk,scope);
        if (scope.equals("changed") && active.equals(candidate)) return "RELOAD OK scope=changed changed=[]";
        var changed=active.changes(candidate);
        var parsed=candidate.validate();
        if (parts.length==4) gameplay.requireSingleMenu(parsed.content().hub(),parts[3]);
        if (!parsed.settings().boot().equals(boot)) throw new IllegalArgumentException("启动配置已变更，需要重启 "+changed);
        if (gameplay.restartRequired(parsed.content())) throw new IllegalArgumentException("地图、保护或显隐默认值变更需要重启 "+changed);
        return publish(candidate,parsed,scope,null);
    }
    private String publish(ConfigFiles candidate,ConfigFiles.Parsed parsed,String scope,Player editor) throws IOException {
        var changed=active.changes(candidate);
        var prior=active.validate();
        // Parse off-thread and publish at a tick boundary.
        var done=new java.util.concurrent.CompletableFuture<Void>();
        MinecraftServer.getSchedulerManager().scheduleNextTick(()->{
            try {
                synchronized (gameplay) {
                    if (editor!=null && !editor(editor,scope)) throw new IllegalStateException("会话或权限已失效");
                    gameplay.extensions.validateReload(changed);
                    try {
                        gameplay.replace(parsed.settings(),parsed.content(),changed,scope.equals("all"));
                        apply(parsed.settings());
                    } catch (RuntimeException error) {
                        try {
                            gameplay.replace(prior.settings(),prior.content(),changed,false);
                            apply(prior.settings());
                        } catch (RuntimeException rollback) {
                            maintenance=true;
                            CONTROL.error("ROLLBACK FAILED 已进入维护模式");
                            error.addSuppressed(rollback);
                        }
                        throw error;
                    }
                    gameplay.extensions.emit(cn.fancraft.lobby.api.FCLExtension.EventType.RELOADED,null,changed);
                }
                done.complete(null);
            } catch (Throwable failure) { done.completeExceptionally(failure); }
        });
        try { done.join(); }
        catch (java.util.concurrent.CompletionException failure) {
            throw new IllegalArgumentException(publicError(failure.getCause()));
        }
        if (!changed.isEmpty()) previous=active;
        active=candidate;
        if (!changed.isEmpty()) generation++;
        return "RELOAD OK scope="+scope+" changed="+changed;
    }

    private void module(String action,String id) {
        if (safe && !action.equals("info")) throw new IllegalStateException("安全模式禁止切换模块");
        switch (action) {
            case "enable" -> modules.enable(id);
            case "disable" -> modules.disable(id);
            case "reload" -> { modules.disable(id); modules.enable(id); }
            case "info" -> { }
            default -> throw new IllegalArgumentException("未知模块操作");
        }
        CONTROL.info("{}",modules.status().stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未知模块")));
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed=true;
        boolean started=ready;
        ready=false;
        try {
            if (sessions!=null) sessions.close();
            resources.close();
            if (bus.size()!=0) throw new IllegalStateException("事件注册残留");
            if (started) {
                Files.delete(marker);
                CONTROL.info("STOPPED 保存完成 listeners=0");
            }
        } catch (Exception ex) {
            CONTROL.error("停服异常，保留恢复标记",ex);
            throw new IllegalStateException("未正常关闭",ex);
        }
    }
}
