package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.HubPlan;
import cn.fancraft.lobby.services.Settings;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class HubContentTest {
    @TempDir Path root;
    @BeforeEach void initialize() throws IOException {
        Settings.initialize(root);
        Gameplay.initialize(root);
    }
    private void change(String file,String from,String to) throws IOException {
        Path path=root.resolve("modules/"+file+"/config.yml");
        var source=Files.readString(path);
        assertTrue(source.contains(from));
        Files.writeString(path,source.replace(from,to));
    }
    @Test void loadsDefaultsAndResolvesMixedLayouts() throws IOException {
        var plan=Gameplay.read(root).hub();
        assertEquals(2,plan.npcs().size());
        assertEquals(3,plan.hotbar().size());
        assertEquals("fcl:item/home",plan.menus().get(plan.main()).slots().get(15).item());
        assertEquals("fcl:item/survival",plan.menus().get("fcl:menu/servers").slots().get(2).item());
        assertFalse(plan.restartRequired(Gameplay.read(root).hub()));
        change("world","radius: 56","radius: 40");
        var next=Gameplay.read(root).hub();
        assertTrue(plan.restartRequired(next));
        assertTrue(next.world().inside(48.5,65,8.5));
        assertFalse(next.world().inside(48.6,65,8.5));
        assertFalse(next.world().inside(Double.NaN,65,8.5));
    }
    @Test void rejectsDuplicateSlotsUnknownTargetsAndMapTraversal() throws IOException {
        change("menu","\"1\":","\"1,1\":");
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(root));
        change("menu","\"1,1\":","\"1\":");
        change("menu","fcl:menu/servers:","fcl:menu/other:");
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(root));
        change("menu","fcl:menu/other:","fcl:menu/servers:");
        change("world","source: generated","source: ../outside");
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(root));
    }
    @Test void validatesSkinAndPreventsPrivateHolograms() throws IOException {
        change("npc","type: mannequin","type: mannequin\n    skin: {name: TestPlayer}");
        assertEquals("TestPlayer",Gameplay.read(root).hub().npcs().get("fcl:npc/guide").skin().name());
        change("npc","name: TestPlayer","textures: test");
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(root));
        change("npc","textures: test","name: TestPlayer");
        change("hologram","%server_online%","%player_name%");
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(root));
    }
    @Test void clickFallbackAndMenuPermission() throws IOException {
        Map<String,String> actions=Map.of("click","a","right","b","shift-right","c");
        assertEquals("a",PlayerPanel.action(actions,false,false));
        assertEquals("b",PlayerPanel.action(actions,true,false));
        assertEquals("c",PlayerPanel.action(actions,true,true));
        change("menu","rows: 3","rows: 3\n    permission: fcl.menu.main");
        HubPlan hub=Gameplay.read(root).hub();
        assertEquals("fcl.menu.main",hub.menus().get(hub.main()).permission());
        change("menu","permission: fcl.menu.main","permission: fcl.*");
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(root));
    }
    @Test void snapshotsRejectTruncatedOrChangedFiles() throws IOException {
        Path dir=Files.createDirectories(root.resolve("worlds/hub/region"));
        assertThrows(IOException.class,()->MapSnapshot.prepare(root,"hub"));
        Path mca=dir.resolve("r.0.0.mca");
        Files.write(mca,new byte[8]);
        assertThrows(IOException.class,()->MapSnapshot.prepare(root,"hub"));
        Files.write(mca,new byte[8192]);
        Path snapshot=MapSnapshot.prepare(root,"hub");
        Path copied=snapshot.resolve("region/r.0.0.mca");
        assertFalse(Files.isSameFile(mca,copied));
        assertEquals(snapshot,MapSnapshot.prepare(root,"hub"));
        Files.write(copied,new byte[8]);
        assertThrows(IOException.class,()->MapSnapshot.prepare(root,"hub"));
        assertEquals(8192,Files.size(mca));
        Files.write(mca,new byte[9000]);
        assertNotEquals(snapshot,MapSnapshot.prepare(root,"hub"));
    }
    @Test void blockDataDoesNotExposeInventories() {
        var source=CompoundBinaryTag.builder().putString("Items","private").putString("LootTable","secret")
                .putString("front_text","decor").build();
        var filtered=LobbyWorld.stripInventory(source);
        assertNull(filtered.get("Items"));
        assertNull(filtered.get("LootTable"));
        assertEquals("decor",filtered.getString("front_text"));
        assertEquals("private",source.getString("Items"));
    }

    @Test void templatesComponentsAndProfileConditionsSurviveRecompile() throws IOException {
        change("menu","menus:", """
                templates:
                  framed: {rows: 3, fill: border}
                components:
                  border:
                    item: fcl:item/home
                    states:
                      - {condition: {type: permission, permission: fcl.test}, item: fcl:item/back}
                menus:""");
        change("menu","rows: 3\n    timeout","extends: framed\n    timeout");
        change("hotbar","selected: 1","""
                selected: 1
                profiles:
                  - condition: {type: permission, permission: fcl.test}
                    slots: {"offhand": {item: fcl:item/back, frames: [fcl:item/home], refresh: 500ms}}""");
        var plan=Gameplay.read(root).hub();
        var slots=plan.menus().get(plan.main()).slots();
        assertEquals(27,slots.size());
        assertEquals("fcl:item/back",slots.get(0).states().getFirst().item());
        assertEquals("fcl:item/servers",slots.get(11).item());
        assertEquals(2,plan.profiles().getFirst().slots().get(45).frames().size());
        assertEquals(plan.menus(),Gameplay.read(root).hub().menus());
    }

    @Test void rejectsBrokenMenuResourcesBeforePublication() throws IOException {
        Path file=root.resolve("modules/menu/config.yml");
        String original=Files.readString(file);
        for (String bad:List.of("extends: missing","fill: missing","fill: {item: fcl:item/back, refresh: 1ms}",
                "pages: {slots: [11], entries: [{item: fcl:item/home}]}",
                "fill: {item: fcl:item/home, states: [{item: fcl:item/back}]}",
                "on-open: fcl:action/missing","condition: fcl:condition/missing")) {
            Files.writeString(file,original.replace("rows: 3","rows: 3\n    "+bad));
            assertThrows(IllegalArgumentException.class,()->Gameplay.read(root),bad);
        }
        Files.writeString(file,original.replace("menus:","templates: {a: {extends: b}, b: {extends: a}}\nmenus:"));
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(root));
    }

    @Test void validatesItemComponents() throws IOException {
        Path file=root.resolve("modules/shared/examples.yml");
        String header="config-version: 1\nitems:\n  fcl:item/test:\n    material: player_head\n    ";
        for (String bad:List.of("head: {name: Alex, uuid: bad}","head: {textures: not_base64}",
                "dye: invalid","enchantments: {unbreaking: 0}","enchantments: {unknown: 1}","on-held: unknown")) {
            Files.writeString(file,header+bad);
            assertThrows(IllegalArgumentException.class,()->Gameplay.read(root),bad);
        }
        Files.writeString(file,header+"head: {name: Alex}\n    enchantments: {unbreaking: 2}\n    dye: \"#12ab34\"");
        var style=Gameplay.read(root).program().items().get("fcl:item/test").style();
        assertEquals(0x12ab34,style.dye());
        assertEquals("Alex",style.owner());
        assertEquals(2,style.enchantments().get("unbreaking"));
    }
}
