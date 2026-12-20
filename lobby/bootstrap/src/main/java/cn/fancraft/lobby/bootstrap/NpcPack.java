package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.HubPlan;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

final class NpcPack {
    private NpcPack() {}
    static Path export(Path root,HubPlan plan) throws IOException {
        var assets=new TreeMap<String,Boolean>();
        for (var npc:plan.npcs().values()) if (npc.skin()!=null) {
            var skin=npc.skin();
            if (skin.png()!=null) assets.put(skin.png(),false);
        }
        for (var npc:plan.npcs().values()) if (npc.skin()!=null && npc.skin().cape()!=null) {
            if (Boolean.FALSE.equals(assets.put(npc.skin().cape(),true))) throw new IOException("披风与身体不能共用同一文件");
        }
        if (assets.isEmpty()) throw new IOException("未配置本地 PNG");
        Path output=ConfigFiles.path(root,"data/npc-pack.zip");
        Files.createDirectories(output.getParent());
        Path temp=Files.createTempFile(output.getParent(),"npc-",".tmp");
        try {
            try (var zip=new ZipOutputStream(Files.newOutputStream(temp))) {
                zip.putNextEntry(new ZipEntry("pack.mcmeta"));
                zip.write("""
                    {"pack":{"description":"FanCraft NPC","min_format":[75,0],"max_format":[75,0]}}
                    """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                for (var entry:assets.entrySet()) {
                    String file=entry.getKey();
                    Path image=ConfigFiles.path(root,"modules/npc/skins/"+file);
                    if (!Files.isRegularFile(image,LinkOption.NOFOLLOW_LINKS) || Files.size(image)>262144)
                        throw new IOException("缺少或过大的贴图 "+file);
                    var reader=ImageIO.getImageReadersByFormatName("PNG").next();
                    try (var raw=Files.newInputStream(image,LinkOption.NOFOLLOW_LINKS);
                         var input=new MemoryCacheImageInputStream(raw)) {
                        reader.setInput(input);
                        if (reader.getWidth(0)!=64 || reader.getHeight(0)!=(entry.getValue()?32:64))
                            throw new IOException("贴图尺寸错误 "+file);
                        zip.putNextEntry(new ZipEntry("assets/fancraft/textures/npc/"+file));
                        if (!ImageIO.write(reader.read(0),"png",zip)) throw new IOException("无法编码 "+file);
                    } finally {reader.dispose();}
                }
            }
            return Files.move(temp,output,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {Files.deleteIfExists(temp);}
    }
}
