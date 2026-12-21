package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.services.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import java.io.IOException;

class OperationsTest {
    @TempDir Path root;
    @BeforeEach void setup() throws IOException {
        Settings.initialize(root);
        Gameplay.initialize(root);
    }
    @Test void completeMissingFieldsAndFilesWithoutOverwritingUserChoices() throws Exception {
        var config=root.resolve("config.yml");
        String original="config-version: 1\n# must survive\nserver-id: custom\n";
        Files.writeString(config,original);
        Files.delete(root.resolve("modules/movement/config.yml"));
        Files.writeString(root.resolve("configs/security.yml"),"config-version: 1\nsecret-env: MY_SECRET\n");
        var current=ConfigFiles.capture(root);
        var complete=current.complete();
        assertEquals(3,current.differences(complete).size());
        assertEquals(original,Files.readString(config));
        String backup=current.install(root,complete);
        assertEquals(original,Files.readString(root.resolve("data/backups/config/"+backup+"/config.yml")));
        assertTrue(Files.readString(config).startsWith(original));
        assertEquals("custom",complete.validate().settings().boot().id());
        assertEquals("MY_SECRET",complete.validate().settings().boot().secretEnv());
        assertEquals(complete,complete.complete());
    }
    @Test void rejectUnknownFieldsAndMissingVersion() throws Exception {
        var config=root.resolve("config.yml");
        for (String input:List.of("config-version: 1\nwrong: false","server-id: custom","config-version: 20")) {
            Files.writeString(config,input);
            assertThrows(IllegalArgumentException.class,()->ConfigFiles.capture(root).complete());
            assertEquals(input,Files.readString(config));
        }
    }
    @Test void consistentSnapshotRecoveryAndBoundedCache() throws Exception {
        var database=new DatabaseFiles(root,true);
        var path=root.resolve("data/local-test.db");
        var id=UUID.randomUUID();
        String backup;
        try (var store=new SqliteStore(path,512,15,false)) {
            store.enter(id,"test",10).join();
            store.lookup(id).join();
            assertTrue(store.metrics().contains("dbHits=1"));
            store.addTime(id,1234).join();
            assertEquals(1234,store.lookup(id).join().orElseThrow().totalMillis());
            store.lastServer(id,"fabric").join();
            assertEquals("fabric",store.lookup(id).join().orElseThrow().lastServer());
            backup=database.backup();
            assertTrue(database.verifyBackup(backup).contains("players=1"));
            for (int i=0;i<260;i++) store.enter(UUID.randomUUID(),"test",22).join();
            assertTrue(store.metrics().contains("dbCache=256"));
        }
        assertTrue(database.check().contains("players=261"));
        assertThrows(IOException.class,()->new DatabaseFiles(root,false).restore(backup));
        assertThrows(IOException.class,()->database.restore("../unsafe"));
        Files.writeString(path,"corrupt");
        String archive=database.restore(backup);
        assertEquals("corrupt",Files.readString(root.resolve("data/backups/sqlite/local-test/"+archive+"/local-test.db")));
        assertTrue(database.check().contains("players=1"));
        Files.writeString(root.resolve("data/backups/sqlite/local-test/"+backup+"/snapshot.db"),"corrupt");
        assertThrows(IOException.class,()->database.restore(backup));
        assertTrue(database.check().contains("players=1"));
        Files.writeString(root.resolve("data/local-test.restore"),"interrupted");
        assertThrows(IOException.class,database::ready);
    }
    @Test void migrationNeverCopiesCredentialsOrCommands() throws Exception {
        var source=Files.createDirectories(root.resolve("old/plugins"));
        var menu=Files.createDirectories(source.resolve("TrMenu/menus")).resolve("Games.yml");
        var input="Layout: ['    B    ']\nIcons:\n  B:\n    display: {material: diamond}\n    actions: ['console: op player']\n";
        Files.writeString(menu,input);
        Files.writeString(Files.createDirectories(source.resolve("SuperLobbyDeluxe")).resolve("config.yml"),
                "spawn: {x: 8, y: 65, z: 8}\npassword: fixture-secret\n");
        Files.writeString(Files.createDirectories(source.resolve("ZNPCsPlus/npcs")).resolve("a.yml"),
                "location: {x: 1, y: 65, z: 3}\n");
        Files.writeString(source.resolve("ZNPCsPlus/npcs/b.yml"),"broken: [");
        var old=ConfigFiles.capture(root);
        String result=LeafImport.run(root,source);
        assertTrue(result.contains("converted=3 skipped=1"),result);
        assertEquals(old,ConfigFiles.capture(root));
        assertEquals(input,Files.readString(menu));
        var output=root.resolve(result.split(" ")[0]);
        assertTrue(Files.readString(output.resolve("items.yml")).contains("DIAMOND"));
        // Merge the generated fragments into real default modules and run the full parser.
        var combined=new TreeMap<>(old.files());
        var yaml=new org.yaml.snakeyaml.Yaml();
        for (var pair:Map.of("npcs","modules/npc/config.yml","items","modules/shared/lobby.yml",
                "menus","modules/menu/config.yml").entrySet()) {
            Map<String,Map<String,Object>> section=yaml.load(combined.get(pair.getValue()));
            section.get(pair.getKey()).putAll(yaml.load(Files.readString(output.resolve(pair.getKey()+".yml"))));
            combined.put(pair.getValue(),yaml.dumpAsMap(section));
        }
        new ConfigFiles(combined).validate();
        try (var files=Files.list(output)) {
            for (var path:files.toList()) {
                String draft=Files.readString(path);
                assertFalse(draft.contains("fixture-secret") || draft.contains("op player"));
            }
        }
    }
}
