package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.HubPlan;
import net.minestom.server.*;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.*;
import net.minestom.server.instance.anvil.AnvilLoader;
import net.minestom.server.instance.block.Block;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

final class LobbyWorld {
    final InstanceContainer instance;
    final HubPlan.World settings;
    final Pos spawn;
    final Path snapshot;
    final Decorations decorations;
    private final List<Pos> choices=new ArrayList<>();
    private final Set<Chunk> permanent=new HashSet<>();
    private final Map<Chunk,Integer> scenePins=new HashMap<>();
    synchronized Runnable pinScene(Pos at) {
        var chunk=instance.loadChunk(at.chunkX(),at.chunkZ()).join();
        scenePins.merge(chunk,1,Integer::sum);
        return () -> {
            synchronized (this) { scenePins.computeIfPresent(chunk,(k,v)->v==1?null:v-1); }
        };
    }
    synchronized int pinned() { return scenePins.size(); }
    private final Map<Chunk,Long> idle=new HashMap<>();
    private long unloaded;

    LobbyWorld(Path root,HubPlan.World settings) throws IOException {
        this.settings=settings;
        spawn=pos(settings.spawn());
        boolean generated=settings.source().equals("generated");
        snapshot=generated?null:MapSnapshot.prepare(root,settings.source());
        decorations=new Decorations(root,settings);
        ChunkLoader loader=generated?ChunkLoader.noop():new AnvilLoader(snapshot) {
            @Override public void loadInstance(Instance instance) { /* 不读写 level.dat */ }
            @Override public void saveInstance(Instance instance) { throw new UnsupportedOperationException("只读地图"); }
            @Override public void saveChunk(Chunk chunk) { throw new UnsupportedOperationException("只读地图"); }
        };
        instance=MinecraftServer.getInstanceManager().createInstanceContainer(loader);
        instance.setTimeRate(0);
        instance.setTime(settings.time());
        if (!generated) instance.setChunkSupplier((instance,x,z) -> new DynamicChunk(instance,x,z) {
            @Override public void setBlock(int bx,int by,int bz,Block block) {
                if (block.hasNbt()) block=block.withNbt(stripInventory(block.nbtOrEmpty()));
                super.setBlock(bx,by,bz,block);
            }
        });
        if (generated) instance.setGenerator(unit -> {
            int x0=unit.absoluteStart().blockX(),z0=unit.absoluteStart().blockZ(),y=spawn.blockY()-1;
            var terrain=unit.modifier();
            terrain.fillHeight(Math.max(-64,y-2),y+1,Block.STONE);
            for (int x=x0;x<x0+16;x++) for (int z=z0;z<z0+16;z++) {
                int dx=Math.abs(x-spawn.blockX()),dz=Math.abs(z-spawn.blockZ());
                int ring=Math.max(dx,dz);
                Block tile=ring==7 || ring==12?Block.POLISHED_BLACKSTONE:
                        (dx+dz)%6==0?Block.CALCITE:Block.SMOOTH_QUARTZ;
                if (dx==0 || dz==0) tile=ring%4==0?Block.SEA_LANTERN:Block.CHISELED_QUARTZ_BLOCK;
                if (dx==7 && dz==7) {
                    for (int i=1;i<=4 && y+i<320;i++) terrain.setBlock(x,y+i,z,Block.QUARTZ_PILLAR);
                    if (y+5<320) terrain.setBlock(x,y+5,z,Block.SEA_LANTERN);
                }
                terrain.setBlock(x,y,z,tile);
            }
        });
    }

    static CompoundBinaryTag stripInventory(CompoundBinaryTag nbt) {
        return CompoundBinaryTag.builder().put(nbt).remove("Items").remove("LootTable")
                .remove("LootTableSeed").remove("RecordItem").remove("Book").build();
    }
    static Pos pos(HubPlan.Point p) { return new Pos(p.x(),p.y(),p.z(),p.yaw(),p.pitch()); }
    void prepare() {
        int radius=settings.warmup();
        for (int x=-radius;x<=radius;x++) for (int z=-radius;z<=radius;z++)
            permanent.add(instance.loadChunk(spawn.chunkX()+x,spawn.chunkZ()+z).join());
        decorations.sync(instance);
        if (!safe(spawn)) throw new IllegalStateException("固定出生点不安全 "+spawn);
        for (var point:settings.alternatives()) {
            Pos at=pos(point);
            pin(at);
            if (safe(at)) choices.add(at);
            else Lobby.CONTROL.warn("跳过不安全的备选出生点 {}",at);
        }
    }
    void pin(Pos at) { permanent.add(instance.loadChunk(at.chunkX(),at.chunkZ()).join()); }
    Pos arrival() { return choices.isEmpty()?spawn:choices.get(ThreadLocalRandom.current().nextInt(choices.size())); }
    boolean safe(Pos at) {
        if (outside(at) || !instance.isChunkLoaded(at)) return false;
        Block below=instance.getBlock(at.sub(0,1,0));
        return below.isSolid() && !Set.of("magma_block","cactus","campfire","soul_campfire","powder_snow","pointed_dripstone").contains(below.key().value())
                && instance.getBlock(at).isAir() && instance.getBlock(at.add(0,1,0)).isAir();
    }
    boolean outside(Pos p) {
        return p.y()<=settings.rescue() || !settings.inside(p.x(),p.y(),p.z());
    }
    synchronized void reap() {
        long now=System.nanoTime();
        decorations.sync(instance);
        for (var chunk:List.copyOf(instance.getChunks())) {
            if (permanent.contains(chunk) || scenePins.containsKey(chunk)) { idle.remove(chunk); continue; }
            if (!chunk.getViewers().isEmpty() || instance.getPlayers().stream().anyMatch(p ->
                    Math.max(Math.abs(chunk.getChunkX()-p.getPosition().chunkX()),
                            Math.abs(chunk.getChunkZ()-p.getPosition().chunkZ()))<=ServerFlag.CHUNK_VIEW_DISTANCE)) {
                idle.remove(chunk);
            } else if (now-idle.computeIfAbsent(chunk,k -> now)>=settings.idle()*1_000_000_000L) {
                idle.remove(chunk);
                decorations.unload(chunk);
                instance.unloadChunk(chunk);
                unloaded++;
            }
        }
    }
    int permanent() { return permanent.size(); }
    long unloaded() { return unloaded; }
}
