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
    @Test void groupInheritanceDeniesAndProxyOptIn() throws Exception {
        Settings.initialize(root);
        UUID admin=UUID.randomUUID(), user=UUID.randomUUID();
        Path file=root.resolve("configs/permissions.yml");
        String source="""
                config-version: 1
                administrators: ["%s"]
                default-permissions: [fcl.fly]
                default-groups: [visitor]
                groups:
                  visitor: {allow: [fcl.help]}
                  member: {allow: [fcl.home], deny: [fcl.fly]}
                  vip: {inherits: [member], weight: 10, allow: [fcl.fly], prefix: "+", proxy: true}
                  staff: {inherits: [vip], weight: 20, allow: [fcl.staff]}
                members:
                  "%s": [staff]
                titles:
                  star: {text: "★", permission: fcl.home}
                """.formatted(admin,user);
        Files.writeString(file,source);
        var roles=Settings.read(root).permissions();
        assertTrue(roles.allowed(admin,"fcl.staff"));
        assertTrue(roles.allowed(user,"fcl.home"));
        assertFalse(roles.allowed(user,"fcl.fly"));
        assertEquals("staff",roles.access(user,false,Set.of()).primary());
        var local=roles.access(user,true,Set.of("vip"));
        assertEquals(Set.of("visitor"),local.groups());
        assertFalse(local.allowed("fcl.staff"));
        assertFalse(roles.access(admin,true,Set.of()).admin());
        var guest=UUID.randomUUID();
        var proxy=roles.access(guest,false,Set.of("staff","vip","unknown"));
        assertTrue(proxy.allowed("fcl.home"));
        assertTrue(proxy.allowed("fcl.help"));
        assertFalse(proxy.allowed("fcl.staff"));
        assertFalse(roles.allowed(guest,"fcl.home"));
        assertEquals("+",proxy.prefix());
        for (String bad:List.of(source.replace("[member]","[staff]"),source.replace("[member]","[missing]"),
                source.replace("fcl.staff","fcl.*"),source.replace("proxy: true","proxy: 1"),
                source.replace(user.toString(),"bad-id"),source.replace("[visitor]","[missing]"),
                source.replace("star:","none:"),source.replace("weight: 10","weight: 10001"))) {
            Files.writeString(file,bad);
            assertThrows(IllegalArgumentException.class,()->Settings.read(root));
        }
    }
}
