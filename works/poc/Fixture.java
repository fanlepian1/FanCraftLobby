import net.minestom.server.MinecraftServer;
import net.minestom.server.instance.anvil.AnvilLoader;
import net.minestom.server.instance.block.Block;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 离线生成 Anvil 替代地图，走与外部副本相同的读盘路径。
 * 仅创建新目录，已有地图不允许覆盖。
 */
public class Fixture {
    public static void main(String[] args) throws Exception {
        var path = Files.createDirectory(Path.of(args[0]));
        var server = MinecraftServer.init();
        try {
            var world = MinecraftServer.getInstanceManager().createInstanceContainer(new AnvilLoader(path));
            Block[] tiles = {Block.SMOOTH_STONE,Block.STONE_BRICKS,Block.POLISHED_ANDESITE,Block.COBBLESTONE};
            world.setGenerator(unit -> {
                int x0=unit.absoluteStart().blockX(), z0=unit.absoluteStart().blockZ();
                var blocks=unit.modifier();
                blocks.fillHeight(50,64,Block.STONE);
                for(int x=x0;x<x0+16;x++) for(int z=z0;z<z0+16;z++) {
                    int a=x&15, b=z&15;
                    blocks.setBlock(x,64,z,tiles[Math.floorMod((x*31^z*43) + (x*z>>3),4)]);
                    int ring = Math.max(Math.abs(x-8),Math.abs(z-8));
                    if(ring<56 || a==0 || b==0) continue;
                    int h=8+Math.floorMod((x0>>4)*17+(z0>>4)*11,24);
                    if(a==1 || a==15 || b==1 || b==15) {
                        for(int i=1;i<=h;i++) {
                            Block block = i%4==0?Block.QUARTZ_BLOCK :
                                    (a+b)%3==0?Block.GLASS:Block.BRICKS;
                            blocks.setBlock(x,64+i,z,block);
                        }
                    }
                    blocks.setBlock(x,65+h,z,(a+b)%4==0?Block.SEA_LANTERN:Block.DARK_OAK_PLANKS);
                }
            });
            server.start("127.0.0.1",0);
            for(int x=-8;x<=8;x++) for(int z=-8;z<=8;z++)
                world.saveChunkToStorage(world.loadChunk(x,z).join()).join();
            System.out.println("Generated 289 chunks at "+path);
        } finally {
            MinecraftServer.stopCleanly();
        }
    }
}
