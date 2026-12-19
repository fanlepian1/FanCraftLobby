package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.services.Settings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class WorldDeploymentTest {
    @TempDir Path root;
    @Test void invalidRegionAllocationAndPayload() throws IOException {
        Path path=root.resolve("r.0.0.mca");
        var buf=ByteBuffer.allocate(12288);
        buf.putInt(0,513).putInt(8192,2).put(8196,(byte)2);
        Files.write(path,buf.array());
        assertEquals(1,WorldDeployment.locations(path).cardinality());
        for (int location:new int[]{257,512,513,769}) {
            Files.write(path,buf.putInt(4,location).array());
            assertThrows(IOException.class,()->WorldDeployment.locations(path));
        }
        Files.write(path,buf.putInt(4,0).putInt(8192,4093).array());
        assertThrows(IOException.class,()->WorldDeployment.locations(path));
        Files.write(path,buf.putInt(8192,2).put(8196,(byte)130).array());
        assertThrows(IOException.class,()->WorldDeployment.locations(path));
    }
    @Test void onlyWorldAndBoundSceneCanChange() throws IOException {
        Settings.initialize(root);
        Gameplay.initialize(root);
        var disk=ConfigFiles.capture(root);
        Path stage=root.resolve("staging/summer");
        assertThrows(IOException.class,()->WorldDeployment.overlay(disk,stage));
        Gameplay.initialize(stage);
        Files.writeString(stage.resolve("modules/menu/config.yml"),"invalid");
        var file=stage.resolve("modules/world/config.yml");
        Files.writeString(file,Files.readString(file).replace("source: generated","source: summer"));
        var candidate=WorldDeployment.overlay(disk,stage);
        assertEquals("summer",candidate.validate().content().hub().world().source());
        assertEquals(java.util.Set.of("world"),disk.changes(candidate));
        assertEquals(disk,ConfigFiles.capture(root));
    }
    @Test void cannotSelectPathsOrIncompleteBackup() {
        assertThrows(IllegalArgumentException.class,()->WorldDeployment.run(root,new String[]{"--world-apply","../foo"}));
        assertThrows(IOException.class,()->WorldDeployment.run(root,new String[]{"--world-rollback","a".repeat(32)}));
        assertFalse(Files.exists(root.resolve("worlds")));
    }
}
