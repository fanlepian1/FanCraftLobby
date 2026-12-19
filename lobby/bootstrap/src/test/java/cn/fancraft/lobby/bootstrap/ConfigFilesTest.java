package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.services.Settings;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ConfigFilesTest {
    @TempDir Path root;
    @BeforeEach void init() throws IOException {
        Settings.initialize(root);
        Gameplay.initialize(root);
    }
    private ConfigFiles read() throws IOException { return ConfigFiles.capture(root); }
    @Test void migrationBacksUpBeforeReplacingAndDoesNotDowngrade() throws IOException {
        var file=root.resolve("configs/security.yml");
        String legacy="# custom\r\nconfig-version: 1 # keep\r\nsecret-env: CUSTOM_ENV\r\n";
        Files.writeString(file,legacy);
        var old=read();
        assertEquals(150,old.validate().settings().commandCooldown());
        String id=old.migrate(root);
        assertEquals(legacy,Files.readString(root.resolve("data/backups/config/"+id+"/configs/security.yml")));
        assertTrue(Files.readString(file).contains("config-version: 2 # keep\r\nsecret-env: CUSTOM_ENV"));
        assertEquals("unchanged",read().migrate(root));
        assertEquals(Set.of("security"),old.changes(read()));
        Files.writeString(file,legacy.replace("1 #","3 #"));
        assertThrows(IllegalArgumentException.class,()->read().migrate(root));
        assertTrue(Files.readString(file).contains("3 #"));
    }
    @Test void backupScopeValidationAndConflict() throws IOException {
        var original=read();
        String id=original.backup(root);
        var menu=root.resolve("modules/menu/config.yml");
        var messages=root.resolve("configs/messages.yml");
        Files.writeString(menu,"malformed");
        Files.writeString(messages,Files.readString(messages)+"\n# unrelated");
        assertThrows(IllegalArgumentException.class,()->read().restore(root,"../escape","all"));
        assertThrows(IllegalArgumentException.class,()->read().restore(root,id,"bad"));
        assertEquals("malformed",Files.readString(menu));
        read().restore(root,id,"menu");
        assertEquals(Set.of("messages"),original.changes(read()));
        Files.writeString(root.resolve("modules/shared/extra.yml"),"config-version: 1\n");
        assertThrows(IOException.class,()->read().restore(root,id,"all"));
        assertTrue(Files.exists(root.resolve("modules/shared/extra.yml")));
    }
    @Test void unrelatedMalformedFileDoesNotEnterScopedSnapshot() throws IOException {
        var current=read();
        Files.writeString(root.resolve("modules/menu/config.yml"),"broken: [");
        var tab=root.resolve("modules/tablist/config.yml");
        Files.writeString(tab,Files.readString(tab)+"\n# updated");
        var disk=read();
        assertThrows(IllegalArgumentException.class,disk::validate);
        var tabOnly=current.select(disk,"tablist");
        tabOnly.validate();
        assertEquals(Set.of("tablist"),current.changes(tabOnly));
        assertEquals(Set.of("menu"),tabOnly.changes(disk));
    }
    @Test void rejectUnsafeOrDuplicateExtensions() throws IOException {
        var path=root.resolve("configs/security.yml");
        var good=Files.readString(path);
        for (var name:List.of("../foo","FCL-GSit","foo, Foo","foo, foo","/tmp/demo")) {
            Files.writeString(path,good.replace("[]","["+name+"]"));
            assertThrows(IllegalArgumentException.class,()->read().validate());
        }
        Files.writeString(path,good.replace("[]","[Demo]"));
        assertTrue(read().validate().settings().boot().extensions().contains("Demo"));
    }
    @Test void checkNeverWrites() throws IOException {
        var snapshot=read();
        snapshot.validate();
        assertEquals(snapshot,read());
        assertTrue(Files.notExists(root.resolve("data/backups")));
        assertFalse(Lobby.publicError(new IllegalArgumentException("authorization: private")).contains("private"));
        assertFalse(Lobby.publicError(new IllegalArgumentException("x\r\ny")).contains("\n"));
    }
}
