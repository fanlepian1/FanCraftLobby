package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.HubPlan;
import net.minestom.server.Auth;
import net.minestom.server.MinecraftServer;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

/** Offline only. Revisions hold configuration, never overwrite or rename a world. */
final class WorldDeployment {
    private WorldDeployment() {}
    private static final List<String> SCENE=List.of("world","npc","hologram");

    static ConfigFiles overlay(ConfigFiles active,Path folder) throws IOException {
        var revision=ConfigFiles.capture(folder);
        for (String scope:SCENE) {
            if (!revision.files().containsKey("modules/"+scope+"/config.yml"))
                throw new IOException("地图修订缺少 "+scope+" 配置");
            active=active.select(revision,scope);
        }
        for (String scope:List.of("travel","region","movement"))
            if (revision.files().containsKey("modules/"+scope+"/config.yml")) active=active.select(revision,scope);
        return active;
    }

    static void run(Path root,String[] args) throws IOException {
        boolean check=args[0].equals("--world-check"), rollback=args[0].equals("--world-rollback");
        if (!(check || rollback || args[0].equals("--world-apply")) ||
                !(check && args.length==1 || args.length==2 && args[1].matches(
                        rollback?"[a-f0-9]{32}":"[a-zA-Z0-9_-]{1,48}")))
            throw new IllegalArgumentException("用法 --world-check [修订] | --world-apply <修订> | --world-rollback <备份ID>");
        ConfigFiles.path(root,"data/instance.lock");
        Files.createDirectories(root.resolve("data"));
        try (var channel=FileChannel.open(root.resolve("data/instance.lock"),StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS); var lock=channel.tryLock()) {
            if (lock==null) throw new IOException("请先停服再检查或切换地图");
            var current=ConfigFiles.capture(root);
            var next=current;
            if (args.length==2) {
                Path folder=ConfigFiles.path(root,(rollback?"data/backups/config/":"staging/")+args[1]);
                if (rollback && !Files.isRegularFile(ConfigFiles.path(folder,".complete")))
                    throw new IOException("找不到完整备份");
                next=overlay(current,folder);
            }
            var plan=next.validate().content();
            System.setProperty("minestom.shutdown-on-signal","false");
            MinecraftServer.init(new Auth.Offline());
            String info;
            try { info=inspect(root,plan); }
            finally { MinecraftServer.stopCleanly(); }
            String previous=check?"none":current.install(root,next);
            System.out.println("WORLD OK op="+args[0]+" previous="+previous+" "+info);
        }
    }

    private static String inspect(Path root,Gameplay.Content content) throws IOException {
        var plan=content.hub();
        var world=new LobbyWorld(root,plan.world());
        List<HubPlan.Point> points=new ArrayList<>(plan.world().alternatives());
        points.add(plan.world().spawn());
        content.travel().warps().values().forEach(w->points.add(w.point()));
        plan.npcs().values().forEach(n->{points.add(n.pos());points.addAll(n.style().route());});
        plan.labels().values().forEach(n->points.add(n.pos()));
        int chunks=0,regions=0;
        String revision="generated";
        if (world.snapshot!=null) {
            revision=world.snapshot.getFileName().toString();
            var required=new HashMap<String,BitSet>();
            for (var point:points) {
                int x=LobbyWorld.pos(point).chunkX(),z=LobbyWorld.pos(point).chunkZ();
                required.computeIfAbsent("r."+(x>>5)+"."+(z>>5)+".mca",k->new BitSet())
                        .set((x&31)+(z&31)*32);
            }
            try (var stream=Files.newDirectoryStream(world.snapshot.resolve("region"),"*.mca")) {
                for (Path file:stream) {
                    BitSet present=locations(file);
                    regions++;
                    chunks+=present.cardinality();
                    BitSet needed=required.remove(file.getFileName().toString());
                    if (needed!=null) {
                        needed.andNot(present);
                        if (!needed.isEmpty()) throw new IOException("出生点或场景绑定区块缺失 "+file.getFileName());
                    }
                }
            }
            if (!required.isEmpty()) throw new IOException("缺少绑定区域 "+required.keySet());
        }
        world.prepare();
        for (var point:plan.world().alternatives()) if (!world.safe(LobbyWorld.pos(point)))
            throw new IOException("备选出生点不安全");
        for (var point:points) world.pin(LobbyWorld.pos(point));
        world.decorations.sync(world.instance);
        for (var entry:content.travel().warps().entrySet()) {
            var pos=LobbyWorld.pos(entry.getValue().point());
            if (!world.safe(pos) || content.travel().regions().at(pos.x(),pos.y(),pos.z()).stream().anyMatch(a->a.portal()!=null))
                throw new IOException("传送点落地不安全或位于传送门内 "+entry.getKey());
        }
        return "source="+plan.world().source()+" digest="+revision+" regions="+regions+" chunks="+chunks+
                " loaded="+world.instance.getChunks().size()+" spawn="+world.spawn+" npc="+plan.npcs().size()+
                " holograms="+plan.labels().size()+" menus="+plan.menus().size()+world.decorations.summary()+" warps="+content.travel().warps().size();
    }

    /** Check Anvil location sectors without decoding every NBT payload or allocating the map in memory. */
    static BitSet locations(Path file) throws IOException {
        var chunks=new BitSet(1024);
        var sectors=new BitSet();
        try (var input=new RandomAccessFile(file.toFile(),"r")) {
            long length=input.length();
            if (length<8192 || length%4096!=0) throw new IOException("区域长度无效 "+file.getFileName());
            for (int i=0;i<1024;i++) {
                input.seek(i*4L);
                int slot=input.readInt();
                if (slot==0) continue;
                int first=slot>>>8,count=slot&255;
                int collision=sectors.nextSetBit(first);
                if (first<2 || count==0 || (first+count)*4096L>length || collision>=0 && collision<first+count)
                    throw new IOException("区域扇区无效 "+file.getFileName()+" slot="+i);
                input.seek(first*4096L);
                int bytes=input.readInt();
                if (bytes<2 || bytes>count*4096-4 || (input.readUnsignedByte()&128)!=0)
                    throw new IOException("区块长度无效或使用外置区块 "+file.getFileName()+" slot="+i);
                sectors.set(first,first+count);
                chunks.set(i);
            }
        }
        return chunks;
    }
}
