package cn.fancraft.lobby;

import net.minestom.server.*;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.*;
import net.minestom.server.entity.metadata.display.*;
import net.minestom.server.event.inventory.InventoryPreClickEvent;
import net.minestom.server.event.player.*;
import net.minestom.server.event.server.ServerTickMonitorEvent;
import net.minestom.server.instance.*;
import net.minestom.server.instance.anvil.AnvilLoader;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.*;
import net.minestom.server.item.*;
import net.minestom.server.scoreboard.Sidebar;
import net.minestom.server.timer.TaskSchedule;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

import static net.kyori.adventure.text.Component.text;

/** 仅限本机的离线测量原型。没有代理信任与生产权限层。 */
public final class Poc {
    private static final Pos SPAWN = new Pos(Integer.getInteger("x", 8) + .5,
            Integer.getInteger("y", 65), Integer.getInteger("z", 8) + .5);
    private static final Set<Entity> NPCS = new HashSet<>();
    private static final List<TextDisplayMeta> labels = new ArrayList<>();
    private static final List<Inventory> menus = new ArrayList<>();
    private static final LongAdder moves = new LongAdder(), opens = new LongAdder(),
            pages = new LongAdder(), selections = new LongAdder(), joins = new LongAdder();
    private static final Map<Chunk, Long> idle = new HashMap<>();
    private static final Map<Player, Long> active = new ConcurrentHashMap<>();
    private static final Material[] icons = {Material.COMPASS, Material.DIAMOND, Material.GRASS_BLOCK,
            Material.EMERALD, Material.NETHER_STAR};

    public static void main(String[] args) throws Exception {
        var server = MinecraftServer.init(new Auth.Offline());
        var world = world();
        var events = MinecraftServer.getGlobalEventHandler();
        var metrics = new Metrics();
        events.addListener(ServerTickMonitorEvent.class, e -> metrics.tick(e.getTickMonitor().getTickTime()));
        events.addListener(AsyncPlayerConfigurationEvent.class, e -> {
            e.setSpawningInstance(world);
            e.getPlayer().setRespawnPoint(SPAWN);
        });
        server.start("127.0.0.1", Integer.parseInt(args[0]));
        System.out.println("CORE " + Metrics.resident());
        for (int x=-2;x<=2;x++) for (int z=-2;z<=2;z++)
            world.loadChunk(SPAWN.chunkX()+x, SPAWN.chunkZ()+z).join();
        System.out.println("MAP " + Metrics.resident());
        if (!Boolean.getBoolean("mapOnly")) install(world);
        var scheduler = MinecraftServer.getSchedulerManager();
        scheduler.scheduleTask(() -> {
            reap(world);
            int moving = 0;
            long now = System.nanoTime();
            for (long last : active.values()) if (now - last < 2_000_000_000L) moving++;
            metrics.report(world, moving, moves.sum(), opens.sum(), pages.sum(), selections.sum(), joins.sum());
        }, TaskSchedule.seconds(1), TaskSchedule.seconds(1));
        System.out.println("READY " + MinecraftServer.VERSION_NAME);
        try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(System.in))) {
            while (reader.readLine() instanceof String line && !line.equals("stop")) { }
        } finally { MinecraftServer.stopCleanly(); }
    }

    static InstanceContainer world() throws Exception {
        String path = System.getProperty("world");
        var manager = MinecraftServer.getInstanceManager();
        if (path != null) {
            // 跳过原版加载器会复制 level.dat 的初始化，仅读取区块副本。
            try (var files = Files.list(Path.of(path, "region"))) {
                if (files.noneMatch(p -> p.toString().endsWith(".mca"))) throw new IllegalArgumentException("No .mca");
            }
            return manager.createInstanceContainer(new AnvilLoader(path) {
                @Override public void loadInstance(Instance instance) {}
                @Override public void saveInstance(Instance instance) { throw new UnsupportedOperationException(); }
                @Override public void saveChunk(Chunk chunk) { throw new UnsupportedOperationException(); }
            });
        }
        var world = manager.createInstanceContainer(ChunkLoader.noop());
        world.setGenerator(unit -> {
            int minX = unit.absoluteStart().blockX(), minZ = unit.absoluteStart().blockZ();
            var mod = unit.modifier();
            int y = SPAWN.blockY();
            mod.fillHeight(y-5, y-1, Block.STONE);
            Block[] tiles = {Block.QUARTZ_BLOCK, Block.CALCITE, Block.SMOOTH_STONE, Block.STONE_BRICKS};
            for (int x=minX;x<minX+16;x++) for (int z=minZ;z<minZ+16;z++) {
                mod.setBlock(x,y-1,z,tiles[Math.floorMod((x>>2)+(z>>2),4)]);
                if ((x&15)==1 && (z&15)==1) {
                    for (int i=0;i<6;i++) mod.setBlock(x,y+i,z,Block.QUARTZ_PILLAR);
                    mod.setBlock(x,y+6,z,Block.SEA_LANTERN);
                }
            }
        });
        return world;
    }

    private static void reap(InstanceContainer world) {
        long now = System.nanoTime();
        for (var chunk : List.copyOf(world.getChunks())) {
            int x=chunk.getChunkX(), z=chunk.getChunkZ();
            if (Math.abs(x-SPAWN.chunkX())<=2 && Math.abs(z-SPAWN.chunkZ())<=2) continue;
            if (!chunk.getViewers().isEmpty() || world.getPlayers().stream().anyMatch(p ->
                    Math.max(Math.abs(x-p.getPosition().chunkX()),Math.abs(z-p.getPosition().chunkZ()))
                            <= ServerFlag.CHUNK_VIEW_DISTANCE)) idle.remove(chunk);
            else if (now - idle.computeIfAbsent(chunk, k -> now) > 15_000_000_000L) {
                idle.remove(chunk);
                world.unloadChunk(chunk);
            }
        }
    }

    private static Entity place(Instance world, EntityType type, Pos at) {
        var entity = new Entity(type);
        entity.setNoGravity(true);
        entity.setInstance(world,at).join();
        return entity;
    }

    private static void install(InstanceContainer world) {
        var board = new Sidebar(text("FanCraft Lobby"));
        for (int i=0;i<10;i++) board.createLine(new Sidebar.ScoreboardLine("l"+i, text("Realm "+(i+1)),10-i));
        for (int i=0;i<25;i++) {
            double a = i * Math.PI / 12;
            var pos = i==0 ? SPAWN : SPAWN.add(Math.cos(a)*7,0,Math.sin(a)*7);
            var entity = place(world, i<15 ? EntityType.MANNEQUIN : EntityType.VILLAGER, pos);
            entity.setCustomName(text("Guide "+(i+1)));
            entity.setCustomNameVisible(true);
            NPCS.add(entity);
            if (i<20) for (int line=0;line<4;line++) {
                var label = place(world,EntityType.TEXT_DISPLAY,pos.add(0,2.4+.28*line,0));
                var meta = (TextDisplayMeta)label.getEntityMeta();
                meta.setBillboardRenderConstraints(AbstractDisplayMeta.BillboardConstraints.CENTER);
                meta.setText(text("Hub "+(i+1)+" / "+(line+1)));
                if (line==0) labels.add(meta);
            }
        }
        for (int page=0;page<5;page++) {
            var inv = new Inventory(InventoryType.CHEST_6_ROW, text("FanCraft | "+(page+1)+"/5"));
            for (int i=0;i<54;i++) inv.setItemStack(i,ItemStack.of(icons[i%5])
                    .withCustomName(text(i==53 ? "Next page" : "Realm "+(page*54+i+1))));
            menus.add(inv);
        }
        var events = MinecraftServer.getGlobalEventHandler();
        events.addListener(PlayerSpawnEvent.class, e -> {
            var p=e.getPlayer();
            p.setGameMode(GameMode.ADVENTURE);
            board.addViewer(p);
            joins.increment();
            for (int i=0;i<5;i++) p.getInventory().setItemStack(i,
                    ItemStack.of(icons[i]).withCustomName(text("Page "+(i+1))));
        });
        events.addListener(PlayerDisconnectEvent.class, e -> {
            board.removeViewer(e.getPlayer());
            active.remove(e.getPlayer());
        });
        events.addListener(PlayerMoveEvent.class, e -> {
            moves.increment();
            active.put(e.getPlayer(),System.nanoTime());
        });
        events.addListener(PlayerEntityInteractEvent.class,e -> {
            if (NPCS.contains(e.getTarget()) && e.getHand()==PlayerHand.MAIN) {
                opens.increment();
                e.getPlayer().openInventory(menus.getFirst());
            }
        });
        events.addListener(PlayerUseItemEvent.class,e -> {
            int slot=e.getPlayer().getHeldSlot();
            if (slot<5) e.getPlayer().openInventory(menus.get(slot));
        });
        events.addListener(InventoryPreClickEvent.class,e -> {
            e.setCancelled(true);
            int index=menus.indexOf(e.getInventory());
            if (index<0) return;
            if (e.getSlot()==53) {
                pages.increment();
                e.getPlayer().openInventory(menus.get((index+1)%5));
            } else if (e.getSlot()>=0 && e.getSlot()<53) {
                selections.increment();
                e.getPlayer().sendActionBar(text("PoC: Realm "+(index*54+e.getSlot()+1)));
            }
        });
        MinecraftServer.getSchedulerManager().scheduleTask(() -> {
            long seconds=System.currentTimeMillis()/1000;
            int n=world.getPlayers().size();
            board.updateLineContent("l0",text("Online: "+n));
            board.updateLineContent("l1",text("Time: "+seconds));
            for (var label : labels) label.setText(text("Online "+n+" | "+seconds%60));
            for (var p : world.getPlayers()) p.sendPlayerListHeaderAndFooter(text("FanCraft | "+n),text("Time "+seconds));
        },TaskSchedule.seconds(1),TaskSchedule.seconds(1));
    }
}
