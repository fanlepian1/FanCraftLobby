package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.services.Settings;
import net.minestom.server.coordinate.Pos;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import static org.junit.jupiter.api.Assertions.*;

class NpcTest {
    @TempDir Path root;
    ConfigFiles initial;
    @BeforeEach void setup() throws IOException {
        Settings.initialize(root);
        Gameplay.initialize(root);
        initial=ConfigFiles.capture(root);
    }
    ConfigFiles style(String extra) {
        var files=new HashMap<>(initial.files());
        files.put(NpcEditor.FILE,files.get(NpcEditor.FILE).replace("type: mannequin","type: mannequin\n    "+extra));
        return new ConfigFiles(files);
    }
    @Test void validatesAnimationsAndReferences() throws IOException {
        var npc=style("poses: [stand, sneak, sit, sleep, wave]\n    route: [[10,65,12]]\n    look: viewer\n    enter: fcl:action/main")
                .validate().content().hub().npcs().get("fcl:npc/guide");
        assertEquals(2,npc.style().route().size());
        assertTrue(npc.style().dynamic());
        assertFalse(initial.validate().content().hub().npcs().get("fcl:npc/guide").style().dynamic());
    }
    @Test void rejectsInvalidSettings() {
        for (String bad:List.of("speed: 7","route: [[99,65,9]]","range: 0","interval: 1ms","glow: bad",
                "equipment: {helmet: impossible}","look: invalid","poses: [run]","skin: {png: ../face.png}",
                "first: fcl:action/nope","particle: impossible","chance: 1.5","held: nope"))
            assertThrows(IllegalArgumentException.class,()->style(bad).validate(),bad);
    }
    @Test void editorValidatesAndBacksUp() throws IOException {
        Pos pos=new Pos(10,65,12);
        var created=NpcEditor.change(initial,"create demo",pos);
        var renamed=NpcEditor.change(created,"name demo 传送向导",pos);
        var bound=NpcEditor.change(renamed,"bind demo right fcl:action/main",pos);
        assertEquals("传送向导",bound.validate().content().hub().npcs().get("fcl:npc/demo").name());
        assertThrows(IllegalArgumentException.class,()->NpcEditor.change(created,"delete demo",pos));
        assertThrows(IllegalArgumentException.class,()->NpcEditor.change(created,"create demo",pos));
        String id=initial.install(root,bound);
        assertEquals(bound,ConfigFiles.capture(root));
        bound.restore(root,id,"npc");
        assertEquals(initial,ConfigFiles.capture(root));
    }
    @Test void validPackAndAtomicRefusal() throws IOException {
        var hub=style("skin: {png: body.png, cape: wings.png, slim: true}").validate().content().hub();
        var dir=root.resolve("modules/npc/skins");
        for(String file:List.of("body.png","wings.png"))
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(64,file.equals("body.png")?64:32,2),"png",dir.resolve(file).toFile());
        Path file=NpcPack.export(root,hub);
        byte[] old=Files.readAllBytes(file);
        try(var zip=new ZipFile(file.toFile())) {
            assertNotNull(zip.getEntry("assets/fancraft/textures/npc/body.png"));
            assertNotNull(zip.getEntry("assets/fancraft/textures/npc/wings.png"));
        }
        Files.writeString(dir.resolve("wings.png"),"invalid");
        assertThrows(IOException.class,()->NpcPack.export(root,hub));
        assertArrayEquals(old,Files.readAllBytes(file));
    }
}
