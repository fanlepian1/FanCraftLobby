package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.api.PlayerStore;
import cn.fancraft.lobby.api.StoredValue;
import cn.fancraft.lobby.engine.*;
import cn.fancraft.lobby.kernel.Sessions;
import cn.fancraft.lobby.services.*;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.minestom.server.MinecraftServer;
import net.minestom.server.particle.Particle;
import cn.fancraft.lobby.api.FCLExtension.EventType;
import net.minestom.server.network.packet.server.play.ParticlePacket;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.entity.Entity;
import net.minestom.server.network.packet.client.play.ClientClickWindowPacket;
import net.minestom.server.inventory.AbstractInventory;
import net.minestom.server.inventory.TransactionOption;
import net.minestom.server.item.*;
import net.minestom.server.component.DataComponents;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.registry.RegistryKey;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.component.TooltipDisplay;
import net.minestom.server.network.player.ResolvableProfile;
import net.minestom.server.network.player.GameProfile;
import net.minestom.server.sound.SoundEvent;
import net.minestom.server.tag.Tag;
import net.minestom.server.timer.TaskSchedule;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

import static cn.fancraft.lobby.engine.InteractionService.*;

/** Minestom 与平台无关引擎之间的唯一执行适配器。配置 I/O 和存储 I/O 均在锁外。 */
final class Gameplay implements AutoCloseable {
    private static final Tag<String> ID=PlayerPanel.ID;
    private static final String FIRST="fcl:action/first_join";
    private static final List<String> OPTIONS=List.of("private","global","mentions","sidebar","chat","announcements","sounds","particles","holograms","welcome");
    private final Set<UUID> vanished=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private void refreshAll() {
        for (User u:users.values()) {
            u.refreshVisibility();
            u.panel.refresh();
        }
    }
    private static final String JOIN="fcl:action/join", DEMO="fcl:action/demo";
    private static final PlanLoader.Registry REGISTRY=new PlanLoader.Registry() {
        @Override public int stackLimit(String key) {
            var m=Material.fromKey(key);
            if (m==null || m==Material.AIR) return 0;
            // 离线预检只核对材质是否存在。启动后由已初始化的组件注册表读取真实堆叠上限。
            return MinecraftServer.process()==null?64:m.maxStackSize();
        }
        @Override public boolean sound(String key) { return SoundEvent.fromKey(key)!=null; }
        @Override public boolean particle(String key) { return Particle.fromKey(key) instanceof Particle.Simple; }
    };

    static void initialize(Path root) throws IOException {
        Files.createDirectories(root.resolve("modules/npc/skins"));
        Path folder=Files.createDirectories(root.resolve("modules/shared"));
        install(folder.resolve("engine.yml"),"/engine.yml");
        install(folder.resolve("lobby.yml"),"/hub/lobby.yml");
        for (String id:java.util.stream.Stream.concat(HubPlan.FILES.stream(),FeaturePlan.FILES.stream()).toList()) {
            Path dir=Files.createDirectories(root.resolve("modules").resolve(id));
            install(dir.resolve("config.yml"),"/hub/"+id+".yml");
        }
    }
    private static void install(Path path,String resource) throws IOException {
        if (!Files.exists(path)) try (var stream=Gameplay.class.getResourceAsStream(resource)) {
            Files.copy(Objects.requireNonNull(stream),path);
        }
    }
    record Content(Program program,HubPlan hub,FeaturePlan features,TravelPlan travel) {}
    static Content read(Path root) throws IOException {
        return read(ConfigFiles.capture(root).files());
    }
    static Content read(Map<String,String> root) throws IOException {
        Program program=PlanLoader.read(root,REGISTRY);
        if (!program.groups().containsKey(JOIN)) throw new IllegalArgumentException("缺少 "+JOIN);
        var hub=HubPlan.read(root,program);
        for (var item:program.items().values()) for (String key:item.style().enchantments().keySet())
            if (!ENCHANTS.contains(key)) throw new IllegalArgumentException(item.id()+" 未知附魔 "+key);
        hub.npcs().values().forEach(NpcActor::validate);
        var features=FeaturePlan.read(root,program);
        for (var notice:features.messages().notices().values())
            if (notice.sound()!=null && !REGISTRY.sound(notice.sound()))
                throw new IllegalArgumentException("公告音效不存在 "+notice.sound());
        return new Content(program,hub,features,TravelPlan.read(root,program,hub.world()));
    }

    private final Runnable logDiagnostics;
    private final SqliteStore store;
    private final Sessions<Player> sessions;
    private final boolean local;
    private final java.util.function.DoubleSupplier tps;
    private final Map<UUID,User> users=new HashMap<>();
    private final Map<String,StoredValue> global=new HashMap<>();
    private volatile Settings config;
    private final LobbyWorld world;
    final Scene scene;
    final Network network;
    final Community community;
    final Bulletins bulletins;
    final Navigation nav;
    Collection<User> audience() { return users.values(); }
    boolean announce(String name) { return bulletins.broadcast(audience(),name,System.nanoTime()/1_000_000); }
    final Extensions extensions;
    final Displays displays;
    final Pressure pressure=new Pressure();
    private int labelPulse,displayPulse;
    private long displayTime,labelTime;
    private HubPlan hub;
    private Program program;
    private boolean closed;
    private long succeeded,denied,failed,cancelled;
    private long opens,clicks,blocked,npcClicks,hotbarUses,returns,switches;

    Gameplay(SqliteStore store,Sessions<Player> sessions,boolean local,Settings config,Content content,LobbyWorld world,
             java.util.function.DoubleSupplier tps,Runnable logDiagnostics) {
        this.logDiagnostics=logDiagnostics;
        this.store=store;
        this.sessions=sessions;
        this.local=local;
        this.config=config;
        this.program=content.program();
        this.hub=content.hub();
        this.world=world;
        nav=new Navigation(this,world,content.travel(),hub.protection().flight());
        scene=new Scene(world);
        network=new Network(store);
        displays=new Displays(world,content.features());
        bulletins=new Bulletins(content.features().messages());
        community=new Community(this,content.features());
        extensions=new Extensions(this,!local,config.boot().failureLimit());
        this.tps=tps;
    }

    synchronized void requireSingleMenu(HubPlan next,String name) {
        String id=name.startsWith("fcl:menu/")?name:"fcl:menu/"+name;
        if (!hub.menus().containsKey(id) && !next.menus().containsKey(id)) throw new IllegalArgumentException("未知菜单");
        var others=new HashSet<>(hub.menus().keySet());
        others.addAll(next.menus().keySet());
        others.remove(id);
        if (!next.main().equals(hub.main()) || others.stream().anyMatch(k->!Objects.equals(hub.menus().get(k),next.menus().get(k))))
            throw new IllegalArgumentException("同文件包含其他菜单变更，请使用 fcl reload menu");
    }
    synchronized boolean restartRequired(Content next) { return hub.restartRequired(next.hub()); }
    int commandCooldown() { return config.commandCooldown(); }
    synchronized void pulse() { if (!closed) {
            scene.pulse(this);
            long now=System.nanoTime()/1_000_000;
            community.relay();
            for (var user:users.values()) {
                user.panel.pulse();
                if (user.active()) {
                    user.inbox.pulse(now);
                    user.travel.pulse(now);
                }
            }
        } }
    synchronized void labels() {
        if (!closed && labelPulse++%(1<<pressure.level())==0) scene.tick(this,labelTime+=100);
    }
    synchronized void displayPulse() {
        if (!closed && displayPulse++%(1<<pressure.level())==0) displays.pulse(views(),displayTime+=100);
    }
    List<cn.fancraft.lobby.api.FCLExtension.RankingEntry> ranking(User observer,DisplayPlan.Rank rank) {
        if (rank.provider()!=null) return extensions.ranking(rank.provider(),observer.player,rank.source());
        String key="player_"+rank.source();
        record Score(String name,long value) {}
        Comparator<Score> sort=Comparator.comparingLong(Score::value);
        if (!key.equals("player_ping")) sort=sort.reversed();
        return users.values().stream().filter(u->u.active() && observer.visible(u.player))
                .map(u->new Score(u.player.getUsername(),((Number)u.read(key)).longValue()))
                .sorted(sort.thenComparing(Score::name)).limit(50)
                .map(s->new cn.fancraft.lobby.api.FCLExtension.RankingEntry(s.name(),Long.toString(s.value()))).toList();
    }
    synchronized void replace(Settings settings,Content next,Set<String> changed,boolean refreshExtensions) {
        if (closed) throw new IllegalStateException("大厅已关闭");
        if (hub.restartRequired(next.hub())) throw new IllegalArgumentException("保护、显隐默认值或地图变更需要重启");
        boolean engine=changed.contains("shared") || changed.contains("permissions");
        boolean menu=engine || changed.contains("menu") || changed.contains("hotbar");
        boolean commands=engine || changed.contains("command");
        boolean entities=changed.contains("shared") || changed.contains("npc") || changed.contains("hologram");
        Runnable updateCommands=()->community.update(next.features(),changed);
        if (entities) scene.replace(next.hub(),updateCommands);
        else updateCommands.run();
        if (engine || changed.contains("scoreboard") || changed.contains("tablist") || changed.contains("time")) {
            var views=views();
            views.forEach(Displays.View::invalidate);
            displays.replace(next.features());
        }
        boolean notices=changed.contains("announcement") || changed.contains("shared");
        if (notices) bulletins.reload(next.features().messages());
        config=settings;
        if (engine) program=next.program();
        boolean travel=engine || !Collections.disjoint(changed,Set.of("region","travel","movement"));
        if (travel) nav.plan=next.travel();
        hub=next.hub();
        var ids=entities?scene.firstKeys():Set.<String>of();
        for (var user:users.values()) {
            if (changed.contains("permissions")) user.applyAccess();
            if (entities) user.firstSeen.retainAll(ids);
            if (engine) {
                user.engine.replace(program);
                user.clearBar();
            }
            if (notices && !engine) user.inbox.clear();
            if (menu) user.panel.replace(hub,engine);
            if (changed.contains("permissions") && !user.allowed("fcl.vanish")) vanished.remove(user.profile.id());
            if (travel) user.travel.reset(true);
            if (commands || travel) user.player.refreshCommands();
        }
        if (changed.contains("permissions")) refreshAll();
        if (refreshExtensions) extensions.each(cn.fancraft.lobby.api.FCLExtension::reload);
    }
    synchronized void enter(Player player,PlayerStore.Profile profile,Map<String,StoredValue> data) {
        if (closed || !sessions.current(profile.id(),player)) return;
        var old=users.put(profile.id(),new User(player,profile,data));
        if (old!=null) { old.close();vanished.remove(profile.id());refreshAll(); }
        users.get(profile.id()).travel.arrive();
        extensions.each(ext -> ext.join(player));
        extensions.emit(EventType.JOIN,player,Set.of());
        community.announce(player,users.get(profile.id()),true);
        player.refreshCommands();
    }
    private List<Displays.View> views() {
        return users.values().stream().filter(User::active).map(u->u.view).toList();
    }
    boolean permitted(Player p,String permission) {
        return config.permissions().access(p.getUuid(),local,local?Set.of():network.groups(p.getUuid())).allowed(permission);
    }
    Player online(String name) {
        for (User u:users.values()) if (u.active() && u.player.getUsername().equalsIgnoreCase(name)) return u.player;
        return null;
    }
    User current(Player player) {
        if (player==null) return null;
        var u=users.get(player.getUuid());
        return u!=null && u.player==player && u.active()?u:null;
    }
    synchronized void leave(Player player) {
        var u=users.get(player.getUuid());
        if (u!=null && u.player==player) {
            community.announce(player,u,false);
            users.remove(player.getUuid());
            vanished.remove(player.getUuid());
            for (User viewer:users.values()) viewer.view.forget(player.getUuid());
            u.close();
        }
    }
    synchronized void welcome(Player player) {
        var user=current(player);
        if (user!=null && user.option("welcome"))
            user.start(user.first() && program.groups().containsKey(FIRST)?FIRST:JOIN,false,"join",null);
    }
    synchronized void stopWelcome() {
        users.values().forEach(user -> { user.engine.cancel(JOIN); user.engine.cancel(FIRST); });
    }
    synchronized void demo(Player player) {
        var user=current(player);
        if (user==null || !user.allowed("fcl.demo")) {
            denied++;
            player.sendMessage(config.messages().denied());
        } else user.start(DEMO,false,"demo",null);
    }
    synchronized boolean use(Player player,PlayerHand hand) {
        var user=current(player);
        if (user==null || !user.travel.flag("items")) return false;
        if (user.panel.bookActive()) return true;
        String group=user.boundItem(hand,true);
        return group!=null && user.router.route(new Input(player.getAliveTicks(),"item:"+group,hand==PlayerHand.OFF))!=Result.PASS;
    }
    synchronized void swing(Player player,PlayerHand hand) {
        var user=current(player);
        if (user==null || !user.travel.flag("items")) return;
        String group=user.boundItem(hand,false);
        if (group==null) return;
        long sequence=player.getAliveTicks();
        var generation=program;
        // 等同一 tick 的实体攻击事件先仲裁，避免挥手再执行一次快捷栏动作。
        player.scheduleNextTick(ignored -> {
            synchronized (Gameplay.this) {
                if (generation==program && current(player)==user && user.travel.flag("items") && group.equals(user.boundItem(hand,false)))
                    user.router.route(new Input(sequence,"item:"+group,hand==PlayerHand.OFF));
            }
        });
    }
    synchronized void command(Player player,String command) {
        var user=current(player);
        if (user==null) return;
        switch (command) {
            case "spawn" -> user.home();
            case "menu" -> user.open(hub.main());
            case "hide" -> user.visibility("hidden");
            case "show" -> user.visibility("all");
            case "visibility" -> user.toggle();
            default -> throw new IllegalArgumentException();
        }
    }
    synchronized void npc(Player player,Entity target,boolean right,PlayerHand hand) {
        var user=current(player);
        if (user==null || !user.travel.flag("npc")) return;
        var label=scene.hologram(target);
        if (label!=null) {
            if (user==null || player.getOpenInventory()!=null || hand==PlayerHand.OFF) return;
            var action=label.select(user,right,labelTime);
            if (action!=null && user.router.route(new Input(player.getAliveTicks(),"holo:"+action,false))==Result.HANDLED)
                label.activate(user,action,labelTime);
            return;
        }
        var actor=scene.target(player,target);
        if (user==null || actor==null || !actor.allowed(player,user) || player.getOpenInventory()!=null || hand==PlayerHand.OFF) return;
        var def=actor.def;
        String action=PlayerPanel.action(def.actions(),right,player.isSneaking());
        long now=System.nanoTime();
        if (action==null || !actor.roll(user,"click",now)) return;
        if (user.router.route(new Input(player.getAliveTicks(),"npc:"+action,hand==PlayerHand.OFF))==Result.HANDLED) {
            npcClicks++;
        }
    }
    synchronized void input(Player player,Object packet) {
        var user=current(player);
        if (user!=null) user.panel.input(packet);
    }
    synchronized void held(Player player,int slot) {
        var user=current(player);
        if (user!=null && user.travel.flag("items") && !user.panel.isOpen()) {
            String id=user.panel.bound(slot);
            if (id==null || !id.equals(player.getInventory().getItemStack(slot).getTag(ID))) return;
            var item=program.items().get(id);
            if (item.style().held()!=null && user.panel.ready(item)) user.start(item.style().held(),false,"held",null);
        }
    }
    synchronized void click(Player player,ClientClickWindowPacket packet) {
        var user=current(player);
        if (user==null) return;
        String group=user.panel.select(packet);
        if (group==null || user.router.route(new Input(player.getAliveTicks(),"gui:"+group,false))!=Result.HANDLED)
            blocked++;
        else clicks++;
        user.panel.resync();
    }
    synchronized void release(Player player,AbstractInventory inventory) {
        var user=users.get(player.getUuid());
        if (user!=null && user.player==player) user.panel.released(inventory);
    }
    synchronized void tick() {
        boolean refresh=network.tick();
        extensions.tick();
        displays.tick();
        bulletins.tick(users.values(),System.nanoTime()/1_000_000,java.time.Instant.now());
        for (User user:users.values()) if (user.active()) {
            user.syncAccess();
            community.sync(user);
            user.panel.tick();
            if (refresh) user.panel.refresh();
        }
    }
    Object shared(String name) {
        return switch (name) {
            case "server_online" -> sessions.online();
            case "server_max" -> config.boot().capacity();
            case "server_tps" -> {
                double value=tps.getAsDouble();
                yield Double.isFinite(value)?value:null;
            }
            case "memory_used" -> (Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())>>20;
            default -> network.read(name);
        };
    }
    synchronized String diagnostics() {
        return network.diagnostics()+nav.diagnostics()+pressure.diagnostics()+displays.diagnostics()+scene.diagnostics()+" routes="+community.routeCount()+extensions.diagnostics()+community.diagnostics()+
            " boards="+users.values().stream().filter(u->u.view.enabled).count()+
            " engineUsers="+users.size()+" pending="+users.values().stream().mapToInt(u -> u.engine.pending()).sum()+
            " actionsOk="+succeeded+" denied="+denied+" failed="+failed+" cancelled="+cancelled+
            " menus="+users.values().stream().filter(u -> u.panel.isOpen()).count()+" opens="+opens+
            " clicks="+clicks+" blocked="+blocked+" npcClicks="+npcClicks+" hotbarUses="+hotbarUses+
            " returns="+returns+" switches="+switches+" hidden="+users.values().stream().filter(u -> u.visibility.equals("hidden")).count()+
            " vanished="+vanished.size()+" muted="+users.values().stream().filter(u->u.muted).count()+
            " proxyRoles="+users.values().stream().filter(u->!u.remote.isEmpty() && u.access.groups().stream().anyMatch(u.remote::contains)).count()+
            " badges="+users.values().stream().filter(u->!u.badge().equals("none")).count()+bulletins.diagnostics()+community.chatStats();
    }
    @Override public synchronized void close() {
        closed=true;
        users.values().forEach(User::close);
        users.clear();
        vanished.clear();
        global.clear();
        network.close();
        extensions.emit(EventType.STOPPING,null,Set.of());
        extensions.close();
        community.close();
    }

    private record Alarm(long tick,long nanos,Runnable callback) {}
    final class User implements Engine.Actor {
        final Displays.View view;
        final Player player;
        final PlayerStore.Profile profile;
        final Navigation.Session travel;
        private final long connected=System.nanoTime();
        final Engine engine;
        private final Variables.Frame values;
        private final PlayerPanel panel;
        private final Set<String> firstSeen=new HashSet<>();
        boolean passes(HubPlan.Guard guard) { return guard==null || matches(guard.rule()); }
        List<cn.fancraft.lobby.api.FCLExtension.RankingEntry> ranks(DisplayPlan.Rank rank) { return ranking(this,rank); }
        boolean firstNpc(String key,boolean persistent) {
            if (!firstSeen.add(key)) return false;
            if (persistent) {
                if (Boolean.TRUE.equals(preference(key))) return false;
                try { preference(key,true); }
                catch (RuntimeException ex) { Lobby.CONTROL.warn("NPC 首次接近记录未写入");return false; }
            }
            return true;
        }
        private Set<String> remote=Set.of();
        private PlayerPolicy.Access access;
        private volatile boolean seeHidden;
        boolean muted,holograms;
        private long nextControl;
        boolean first() { return profile.visits()==1; }
        private void applyAccess() {
            remote=local?Set.of():network.groups(profile.id());
            access=config.permissions().access(profile.id(),local,remote);
            seeHidden=access.allowed("fcl.vanish.see");
        }
        private void syncAccess() {
            if (local || remote.equals(network.groups(profile.id()))) return;
            applyAccess();
            engine.replace(program);
            clearBar();
            panel.replace(hub,true);
            player.refreshCommands();
            if (!allowed("fcl.vanish") && vanished.remove(profile.id())) refreshAll();
            else refreshVisibility();
        }
        boolean canSee(Player target) {
            return target==player || !vanished.contains(target.getUuid()) || seeHidden;
        }
        private String badge() {
            if (preference("hub_badge") instanceof String id && eligible(id)) return id;
            return "none";
        }
        private boolean eligible(String id) {
            var badge=config.permissions().policy().titles().get(id);
            return badge!=null && (badge.permission()==null || allowed(badge.permission()));
        }
        private String titleText() {
            var current=config.permissions().policy().titles().get(badge());
            return current==null?"":current.text();
        }
        boolean option(String key) {
            return !Boolean.FALSE.equals(preference(key.equals("sidebar")?key:"hub_"+key));
        }
        private boolean setting(String key,String value) {
            if (!active()) return false;
            if (key.equals("visibility")) return value.equals("toggle")?toggle():
                    Set.of("all","hidden","admins").contains(value) && visibility(value);
            if (key.equals("badge")) {
                if (!value.equals("none") && !eligible(value)) return false;
                values.write(Variables.Key.parse("player.hub_badge"),"set",value,0,now());
                for (var viewer:users.values()) viewer.view.invalidate();
            } else {
                if (!OPTIONS.contains(key) || !Set.of("on","off","toggle").contains(value)) return false;
                boolean on=value.equals("toggle")?!option(key):value.equals("on");
                preference(key.equals("sidebar")?key:"hub_"+key,on);
                if (key.equals("sidebar")) { view.enabled=on; view.board(); }
                if (key.equals("holograms")) holograms=on;
                community.changed(this);
            }
            view.invalidate();
            panel.equip(true);
            panel.refresh();
            return true;
        }
        void control(String command,String args) {
            long time=System.nanoTime();
            if (nextControl!=0 && time<nextControl) { player.sendMessage("操作太频繁。"); return; }
            nextControl=time+250_000_000L;
            var parts=args.strip().split(" +");
            switch(command) {
                case "profile" -> {
                    var target=args.isBlank()?this:current(online(args));
                    if (target==null || target!=this && (!allowed("fcl.profile.others") || !canSee(target.player))) {
                        player.sendMessage("无法查看该档案。"); return;
                    }
                    player.sendMessage(target.summary());
                }
                case "settings" -> {
                    if (args.isBlank()) {
                        player.sendMessage("个人设置 · visibility="+visibility+" · /settings <选项> [on|off|toggle]");
                        for (var key:OPTIONS) player.sendMessage(Component.text(key+" = "+(option(key)?"开启":"关闭"))
                                .clickEvent(ClickEvent.runCommand("/settings "+key+" toggle")));
                        return;
                    }
                    if (parts.length>2 || !setting(parts[0],parts.length==1?"toggle":parts[1]))
                        player.sendMessage("设置无效或不可用。");
                    else player.sendMessage("已更新设置 "+parts[0]);
                }
                case "badge" -> {
                    if (args.isBlank()) {
                        player.sendMessage("当前称号 "+badge()+" · /badge none 取消");
                        config.permissions().policy().titles().forEach((id,b)->{
                            if (eligible(id)) player.sendMessage(Component.text(id+" · "+b.text())
                                    .clickEvent(ClickEvent.runCommand("/badge "+id)));
                        });
                    } else player.sendMessage(setting("badge",args)?"已更新称号 "+badge():"称号不可用。");
                }
                case "vanish" -> {
                    if (!allowed("fcl.vanish")) return;
                    boolean hidden=vanished.add(profile.id());
                    if (!hidden) vanished.remove(profile.id());
                    community.changed(this);
                    refreshAll();
                    player.sendMessage(hidden?"已开启隐身":"已关闭隐身");
                }
                case "playerctl" -> manage(parts);
            }
        }
        private String summary() {
            return profile.name()+" · "+access.primary()+" "+titleText()+" · 到访 "+profile.visits()+
                    " 次 · 在线 "+read("player_playtime")+" 秒 · 本次 "+read("player_session")+" 秒"+
                    " · 首次 "+java.time.Instant.ofEpochMilli(profile.firstJoin())+
                    " · 上次子服 "+Objects.toString(profile.lastServer(),"无");
        }
        private void manage(String[] parts) {
            if (!allowed("fcl.players.manage")) return;
            if (parts.length==1 && parts[0].equals("list")) {
                player.sendMessage("在线玩家 "+users.values().stream().filter(u->u.active() && canSee(u.player))
                        .map(u->u.profile.name()).sorted().toList());
                return;
            }
            if (parts.length==2 && !parts[0].equals("check") || parts.length==3 && parts[0].equals("check")) {
                var target=current(online(parts[1]));
                if (target==null || !canSee(target.player)) { player.sendMessage("找不到玩家。");return; }
                if (parts[0].equals("info")) {
                    player.sendMessage(target.summary()+" · "+target.profile.id()+" · "+target.access.groups());return;
                }
                if (parts.length==3 && parts[2].matches("[a-z][a-z0-9.-]{0,95}")) {
                    player.sendMessage(parts[2]+" = "+target.allowed(parts[2]));return;
                }
                if (!Set.of("mute","unmute","spawn","kick").contains(parts[0]) || target.access.admin() ||
                        !allowed("fcl.players."+parts[0])) { player.sendMessage("操作被拒绝。");return; }
                switch(parts[0]) {
                    case "kick" -> target.player.kick("已被管理员移出大厅");
                    case "spawn" -> { if (!target.home()) { player.sendMessage("暂时无法传送。"); return; } }
                    default -> {
                        target.muted=parts[0].equals("mute");
                        community.changed(target);
                        target.player.sendMessage(target.muted?"本次大厅会话已禁言。":"禁言已解除。");
                    }
                }
                Lobby.CONTROL.info("PLAYER action={} actor={} target={}",parts[0],profile.id(),target.profile.id());
                player.sendMessage("已执行 "+parts[0]);
            } else player.sendMessage("/playerctl list | info/check/mute/unmute/spawn/kick <玩家> [节点]");
        }
        private volatile String visibility;
        private long switchAt=Long.MIN_VALUE,homeAt=Long.MIN_VALUE;
        private final InteractionService router=new InteractionService();
        private final List<Alarm> alarms=new ArrayList<>();
        private boolean ticking;
        final Bulletins.Inbox inbox=bulletins.new Inbox(this);
        String channel="local";
        String language() {
            if (preference("hub_language") instanceof String code && !code.equals("auto")) return code;
            var locale=player.getLocale();
            return locale==null?"":locale.toString().toLowerCase(Locale.ROOT);
        }
        void save(String key,Object value) {
            values.write(Variables.Key.parse("player."+key),"set",value,0,now());
        }
        void clearBar() { inbox.clear(); }

        void close() {
            travel.close();
            scene.forget(player,this);
            view.clearBoard();
            extensions.emit(EventType.LEAVE,player,Set.of());
            extensions.each(ext -> ext.leave(player));
            community.leave(player);
            panel.dispose();
            clearBar();
            engine.close();
            alarms.clear();
        }

        User(Player player,PlayerStore.Profile profile,Map<String,StoredValue> data) {
            this.player=player;
            this.profile=profile;
            travel=nav.new Session(this);
            var vars=new Variables(global,data,(key,value) -> {
                if (!store.healthy()) throw new IllegalStateException("存储异常");
                var future=store.variable(profile.id(),key,value);
                future.exceptionally(ex -> { Lobby.CONTROL.error("持久变量写入失败",ex); return null; });
                if (future.isCompletedExceptionally()) throw new IllegalStateException("变量写入被拒绝");
            });
            engine=new Engine(this,vars,program);
            values=vars.new Frame();
            applyAccess();
            holograms=option("holograms");
            Object saved=values.get(Variables.Key.parse("player.hub_visibility"),now());
            visibility=saved instanceof String mode && Set.of("all","hidden","admins").contains(mode)?mode:hub.visibility();
            refreshVisibility();
            panel=new PlayerPanel(player,engine,hub,this,extensions);
            view=displays.new View(this,!Boolean.FALSE.equals(preference("sidebar")));
            router.register(Priority.SECURITY,input -> {
                if (!active()) return Result.DENY;
                if (input.target().startsWith("gui:") || input.target().startsWith("npc:") || input.target().startsWith("holo:")) return Result.PASS;
                return player.getOpenInventory()==null && input.target().startsWith("item:")?Result.PASS:Result.DENY;
            });
            router.register(Priority.GUI,input -> {
                if (!input.target().startsWith("gui:")) return Result.PASS;
                String action=input.target().substring(4);
                if (action.startsWith("@")) panel.navigate(action);
                else start(action,true,"menu",null);
                return Result.HANDLED;
            });
            router.register(Priority.NPC,input -> {
                if (input.target().startsWith("holo:")) return Result.HANDLED;
                if (!input.target().startsWith("npc:")) return Result.PASS;
                start(input.target().substring(4),false,"npc",null);
                return Result.HANDLED;
            });
            router.register(Priority.HOTBAR,input -> {
                String group=input.target().substring(5);
                var stack=player.getItemInHand(input.offhand()?PlayerHand.OFF:PlayerHand.MAIN);
                var item=program.items().get(stack.getTag(ID));
                if (item==null || !panel.ready(item)) return Result.DENY;
                hotbarUses++;
                start(group,false,"hotbar",null);
                return Result.HANDLED;
            });
        }

        String boundItem(PlayerHand hand,boolean right) {
            var stack=player.getItemInHand(hand);
            String id=stack.getTag(ID);
            if (id==null) return null;
            int slot=hand==PlayerHand.OFF?45:(int)player.getHeldSlot();
            if (panel.bookActive() || panel.managed(slot) && !id.equals(panel.bound(slot))) return null;
            var item=program.items().get(id);
            if (item==null || stack.material()!=Material.fromKey(item.material())) return null;
            return item.action(right,player.isSneaking());
        }
        Component render(Template template) { return engine.render(template); }
        boolean matches(Program.Rule rule) { return engine.matches(rule); }
        boolean matches(Program.Rule rule,String arg,String chat) { return engine.matches(rule,arg,chat); }
        Component chat(Template format,String text,Component name) { return engine.chat(format,text,name); }
        @Override public Boolean extensionCondition(String provider,String key,Object input) {
            return extensions.invoke(provider,player,key,input,false);
        }
        @Override public boolean extensionAction(String provider,String key,Object input) {
            return Boolean.TRUE.equals(extensions.invoke(provider,player,key,input,true));
        }
        Object preference(String key) {
            return values.get(Variables.Key.parse("player."+key),now());
        }
        void preference(String key,boolean value) {
            values.write(Variables.Key.parse("player."+key),"set",value,0,now());
        }
        boolean visible(Player target) {
            return target==player || !travel.hidden && canSee(target) && (visibility.equals("all") ||
                    visibility.equals("admins") && !local && config.permissions().admins().contains(target.getUuid()));
        }
        void refreshVisibility() {
            if (view!=null) view.invalidate();
            player.updateViewerRule(other -> !(other instanceof Player target) || visible(target));
        }
        boolean toggle() {
            return visibility(switch (visibility) {
                case "all" -> "hidden";
                case "hidden" -> "admins";
                default -> "all";
            });
        }
        boolean visibility(String mode) {
            long now=System.nanoTime();
            if (now<switchAt) return false;
            switchAt=now+500_000_000L;
            values.write(Variables.Key.parse("player.hub_visibility"),"set",mode,0,System.currentTimeMillis());
            visibility=mode;
            refreshVisibility();
            panel.close();
            panel.equip(true);
            inbox.effect("actionbar",Component.text("玩家可见范围 · "+read("visibility")),2500);
            switches++;
            return true;
        }
        void closePanel() { panel.close(); }
        boolean home() {
            long now=System.nanoTime();
            if (now<homeAt || !world.safe(world.spawn)) return false;
            homeAt=now+500_000_000L;
            panel.close();
            travel.land(world.spawn,"spawn");
            returns++;
            return true;
        }
        boolean open(String id) {
            if (!panel.open(id,true)) return false;
            opens++;
            return true;
        }
        void start(String group,boolean menu,String source,String argument) {
            engine.start(group,menu,source,argument).thenAccept(result -> {
                switch (result) {
                    case SUCCESS -> succeeded++;
                    case DENIED -> denied++;
                    case CANCELLED -> cancelled++;
                    default -> {
                        failed++;
                        Lobby.CONTROL.warn("动作组 {} 已终止 {}",group,result);
                    }
                }
            });
        }
        @Override public boolean active() {
            return !closed && player.isOnline() && sessions.current(profile.id(),player) && store.healthy();
        }
        @Override public boolean allowed(String permission) {
            return !local && !remote.equals(network.groups(profile.id()))?permitted(player,permission):access.allowed(permission);
        }

        @Override public Object read(String key) {
            return switch (key) {
                case "player_name" -> profile.name();
                case "player_group" -> access.primary();
                case "player_groups" -> String.join(",",access.groups());
                case "player_prefix" -> access.prefix();
                case "player_suffix" -> access.suffix();
                case "player_title" -> titleText();
                case "player_title_id" -> badge();
                case "player_new" -> first();
                case "player_first_join" -> profile.firstJoin();
                case "player_last_join" -> profile.lastJoin();
                case "player_session" -> (System.nanoTime()-connected)/1_000_000_000L;
                case "player_vanished" -> vanished.contains(profile.id());
                case "region" -> travel.region();
                case "regions" -> travel.names();
                case "warp" -> travel.warpName;
                case "flying" -> player.isFlying();
                case "world_time" -> world.instance.getTime();
                case "weather" -> displays.weather();
                case "language" -> language();
                case "chat_channel" -> channel;
                case "chat_server" -> config.boot().id();
                case "pref_private","pref_mentions","pref_global","pref_sidebar","pref_chat","pref_announcements","pref_sounds","pref_particles","pref_holograms","pref_welcome" -> option(key.substring(5));
                case "last_server" -> profile.lastServer();
                case "menu_page","menu_pages","menu_search" -> panel==null?null:panel.read(key);
                case "player_country","player_province","player_city","player_isp" -> extensions.placeholder(player,key);
                case "visibility" -> switch (visibility) {
                    case "all" -> "全部";
                    case "admins" -> "仅管理员";
                    default -> "隐藏";
                };
                case "player_uuid" -> profile.id().toString();
                case "sneaking" -> player.isSneaking();
                case "on_ground" -> player.isOnGround();
                case "health" -> (double)player.getHealth();
                case "menu_open" -> panel!=null && panel.isOpen();
                case "player_mode" -> player.getGameMode().name();
                case "player_ping" -> player.getLatency();
                case "player_version" -> MinecraftServer.PROTOCOL_VERSION;
                case "player_visits" -> profile.visits();
                case "player_playtime" -> (profile.totalMillis()+(System.nanoTime()-connected)/1_000_000)/1000;
                case "world" -> "lobby";
                case "x" -> player.getPosition().x();
                case "y" -> player.getPosition().y();
                case "z" -> player.getPosition().z();
                case "hand" -> player.getItemInMainHand().getTag(ID);
                case "welcome" -> config.messages().welcome().replace("{visits}",Long.toString(profile.visits()))
                        .replace("{name}",profile.name());
                default -> key.startsWith("ext_")?extensions.placeholder(player,key):
                        key.startsWith("inventory:")?inventory(key.substring(10)):shared(key);
            };
        }
        private Integer inventory(String id) {
            if (!program.items().containsKey(id)) return null;
            int count=0;
            for (var stack:player.getInventory().getItemStacks())
                if (id.equals(stack.getTag(ID))) count+=stack.amount();
            return count;
        }

        @Override public boolean effect(String action,String target,Component text,Program.RenderedItem item) {
            if ((action.equals("sound") && !option("sounds")) || (action.equals("particle") && !option("particles"))) return true;
            switch (action) {
                case "preference" -> {
                    var parts=target.split(" ",2);
                    return setting(parts[0],parts[1]);
                }
                case "warp" -> { return travel.warp(target); }
                case "notice" -> { return inbox.send(target); }
                case "message" -> player.sendMessage(text);
                case "actionbar","title","subtitle" -> inbox.effect(action,text,3000);
                case "bossbar" -> inbox.effect(action,text,Long.parseLong(target));
                case "particle" -> {
                    if (pressure.level()==2) return true;
                    var p=player.getPosition().add(0,1,0);
                    player.sendPacket(new ParticlePacket(Objects.requireNonNull(Particle.fromKey(target)),
                            p.x(),p.y(),p.z(),0.15f,0.15f,0.15f,0,3));
                }
                case "teleport" -> {
                    if (!allowed("fcl.action.teleport")) return false;
                    String[] pos=target.split(",");
                    var point=player.getPosition().withCoord(Double.parseDouble(pos[0]),Double.parseDouble(pos[1]),Double.parseDouble(pos[2]));
                    if (player.getInstance()!=world.instance || !world.safe(point)) return false;
                    return travel.land(point,"");
                }
                case "sound" -> player.playSound(Sound.sound(Objects.requireNonNull(SoundEvent.fromKey(target)),Sound.Source.MASTER,1,1));
                case "link" -> player.sendMessage(Component.text(target).clickEvent(ClickEvent.openUrl(target)));
                case "broadcast" -> {
                    if (!allowed("fcl.action.broadcast")) return false;
                    MinecraftServer.getConnectionManager().getOnlinePlayers().forEach(p -> p.sendMessage(text));
                }
                case "give" -> {
                    if (!allowed("fcl.action.give")) return false;
                    return player.getInventory().addItemStack(stack(item),TransactionOption.ALL_OR_NOTHING);
                }
                case "remove" -> {
                    if (!allowed("fcl.action.remove")) return false;
                    var inv=player.getInventory();
                    if (inventory(item.id())<item.count()) return false;
                    int left=item.count();
                    for (int i=0;i<inv.getSize() && left>0;i++) {
                        var found=inv.getItemStack(i);
                        if (!item.id().equals(found.getTag(ID))) continue;
                        int take=Math.min(left,found.amount());
                        inv.setItemStack(i,found.amount()==take?ItemStack.AIR:found.withAmount(found.amount()-take));
                        left-=take;
                    }
                    return left==0;
                }
                case "player-command" -> {
                    return switch(target) {
                        case "menu" -> open(hub.main());
                        case "hide" -> visibility("hidden");
                        case "show" -> visibility("all");
                        case "visibility" -> toggle();
                        case "spawn" -> home();
                        default -> false;
                    };
                }
                case "console-command" -> {
                    if (!target.equals("fcl diagnostics")) return false;
                    logDiagnostics.run();
                }
                case "proxy-command" -> { return network.connect(player,target.substring("server ".length())); }
                case "connect" -> { return target.startsWith("group:")?network.group(player,target.substring(6)):network.connect(player,target.equals("last")?profile.lastServer():target); }
                case "close-menu" -> panel.close();
                case "open-menu" -> { return open(target); }
                case "menu-back" -> { return panel.back(); }
                case "spawn" -> { return home(); }
                case "visibility" -> { return toggle(); }
                default -> { return false; }
            }
            return true;
        }

        // 共享玩家 tick，只在有挂起动作时续订一次，取消即可释放闭包。
        @Override public Runnable later(Engine.Delay delay,Runnable callback) {
            var alarm=delay.ticks()?new Alarm(player.getAliveTicks()+delay.amount(),0,callback):
                    new Alarm(-1,nanos()+delay.amount()*1_000_000,callback);
            alarms.add(alarm);
            if (!ticking) schedule();
            return () -> alarms.remove(alarm);
        }
        private void schedule() {
            ticking=true;
            player.scheduler().buildTask(() -> {
                synchronized (Gameplay.this) {
                    for (var alarm:List.copyOf(alarms)) {
                        if ((alarm.tick()>=0?player.getAliveTicks()>=alarm.tick():nanos()-alarm.nanos()>=0)
                                && alarms.remove(alarm)) alarm.callback().run();
                    }
                    ticking=false;
                    if (!alarms.isEmpty()) schedule();
                }
            }).delay(TaskSchedule.nextTick()).schedule();
        }
        @Override public void failure(String group,RuntimeException cause) {
            Lobby.CONTROL.error("动作执行失败 {}",group,cause);
        }
    }

    private static final Set<String> ENCHANTS=Arrays.stream(Enchantment.class.getFields())
            .filter(field->field.getType()==RegistryKey.class).map(field->field.getName().toLowerCase(Locale.ROOT))
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    static ItemStack stack(Program.RenderedItem item) {
        var stack=ItemStack.of(Objects.requireNonNull(Material.fromKey(item.material())),item.count()).withTag(ID,item.id());
        if (item.name()!=null) stack=stack.withCustomName(item.name());
        if (item.model()!=null) stack=stack.withItemModel(item.model());
        if (item.modelData()!=null)
            stack=stack.withCustomModelData(List.of(item.modelData().floatValue()),List.of(),List.of(),List.of());
        var style=item.style();
        if (style.unbreakable()) stack=stack.with(DataComponents.UNBREAKABLE);
        if (style.hideTooltip() || style.hideAttributes())
            stack=stack.with(DataComponents.TOOLTIP_DISPLAY,new TooltipDisplay(style.hideTooltip(),
                    style.hideAttributes()?Set.of(DataComponents.ATTRIBUTE_MODIFIERS):Set.of()));
        if (style.dye()!=null) stack=stack.with(DataComponents.DYED_COLOR,net.kyori.adventure.text.format.TextColor.color(style.dye()));
        if (!style.enchantments().isEmpty()) {
            var keys=new HashMap<RegistryKey<Enchantment>,Integer>();
            style.enchantments().forEach((id,n)->keys.put(RegistryKey.unsafeOf("minecraft:"+id),n));
            stack=stack.with(DataComponents.ENCHANTMENTS,new EnchantmentList(keys));
        }
        if (style.owner()!=null || style.uuid()!=null || style.textures()!=null) {
            var props=style.textures()==null?List.<GameProfile.Property>of():
                    List.of(new GameProfile.Property("textures",style.textures()));
            stack=stack.with(DataComponents.PROFILE,new ResolvableProfile(
                    new ResolvableProfile.Partial(style.owner(),style.uuid(),props)));
        }
        return stack.withLore(item.lore()).withGlowing(item.glow());
    }
}
