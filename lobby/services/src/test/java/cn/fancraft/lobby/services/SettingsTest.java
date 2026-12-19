package cn.fancraft.lobby.services;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SettingsTest {
    @TempDir Path root;

    @Test void initializePreservesUserSettingsAndCreatesMissingFiles() throws IOException {
        Settings.initialize(root);
        var file=root.resolve("config.yml");
        Files.writeString(file,Files.readString(file).replace("max-players: 50","max-players: 31"));
        Files.delete(root.resolve("configs/storage.yml"));
        Settings.initialize(root);
        assertEquals(31,Settings.read(root).boot().capacity());
        assertTrue(Files.isRegularFile(root.resolve("configs/storage.yml")));
    }

    @Test void invalidSnapshotAndUnsafeYamlAreRejected() throws IOException {
        Settings.initialize(root);
        var config=Settings.read(root);
        var file=root.resolve("config.yml");
        var valid=Files.readString(file);
        for (var bad:List.of(valid+"\nmax-players: 3",valid+"\nnull: 0",valid+"\ntypo: 4",
                valid.replace("version: 1","version: 2"),valid.replace(": 50",": 51"),
                valid.replace(": 50",": 0"),valid.replace(": 50",": true"),"!!java.lang.String bad")) {
            Files.writeString(file,bad);
            assertThrows(IllegalArgumentException.class,() -> Settings.read(root));
            assertEquals(50,config.boot().capacity());
        }
    }

    @Test void permissionsUseExactNodesAndCanonicalUuid() throws IOException {
        Settings.initialize(root);
        var file=root.resolve("configs/permissions.yml");
        UUID admin=UUID.randomUUID(),player=UUID.randomUUID();
        var content="config-version: 1\nadministrators: ['"+admin+"']\ndefault-permissions: [fcl.status]\n";
        Files.writeString(file,content);
        var permissions=Settings.read(root).permissions();
        assertTrue(permissions.allowed(admin,"fcl.admin"));
        assertTrue(permissions.allowed(player,"fcl.status"));
        assertFalse(permissions.allowed(player,"fcl.status.admin"));
        Files.writeString(file,content.replace("fcl.status","fcl.*"));
        assertThrows(IllegalArgumentException.class,() -> Settings.read(root));
        Files.writeString(file,content.replace(admin.toString(),"0-0-0-0-1"));
        assertThrows(IllegalArgumentException.class,() -> Settings.read(root));
    }
}
