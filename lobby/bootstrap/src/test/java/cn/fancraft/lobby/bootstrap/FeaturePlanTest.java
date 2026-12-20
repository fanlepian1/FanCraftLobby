package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.FeaturePlan;
import cn.fancraft.lobby.services.Settings;
import java.nio.file.*;
import java.time.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FeaturePlanTest {
    @TempDir Path dir;
    @BeforeEach void init() throws Exception {
        Settings.initialize(dir);
        Gameplay.initialize(dir);
    }
    @Test void clockUsesMinecraftSixAmOriginAndWrapsOffsets() {
        var real=new FeaturePlan.Clock("real",ZoneId.of("Asia/Shanghai"),0,1200,"rain");
        assertEquals(6000,real.ticks(Instant.parse("2026-01-01T04:00:00Z"),0,0));
        assertEquals(18000,real.ticks(Instant.parse("2026-01-01T16:00:00Z"),0,0));
        var cycle=new FeaturePlan.Clock("cycle",ZoneOffset.UTC,-100,60,"clear");
        assertEquals(23900,cycle.ticks(Instant.EPOCH,60000,0));
        assertEquals(11900,cycle.ticks(Instant.EPOCH,30000,0));
    }
    @Test void aliasesCannotOverrideBuiltinsOrOtherRoutes() throws Exception {
        Path file=dir.resolve("modules/command/config.yml");
        var old=Files.readString(file);
        for (String name:new String[]{"menu","ride","servers","hub","fcl","ipinfo"}) {
            Files.writeString(file,old.replace("[lobby]","["+name+"]"));
            assertThrows(IllegalArgumentException.class,()->Gameplay.read(dir));
        }
    }
    @Test void validatesStylesConditionsAndActionReferences() throws Exception {
        Path file=dir.resolve("modules/command/config.yml");
        var old=Files.readString(file);
        Files.writeString(file,old.replace("fcl:action/home","fcl:action/missing"));
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(dir));
        Files.writeString(file,old+"    condition: {type: compare, key: player_province, value: 福建省}\n");
        assertNotNull(Gameplay.read(dir).features().commands().get("servers").condition());
        Files.writeString(file,old);
        Path tab=dir.resolve("modules/tablist/config.yml");
        Files.writeString(tab,Files.readString(tab).replace("%server_online%","%unknown_key%"));
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(dir));
    }
    @Test void weatherAndChatFailBeforePublication() throws Exception {
        Path file=dir.resolve("modules/time/config.yml");
        var old=Files.readString(file);
        Files.writeString(file,old.replace("weather: clear","weather: random"));
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(dir));
        Files.writeString(file,old);
        Path chat=dir.resolve("modules/chat/config.yml");
        Files.writeString(chat,Files.readString(chat).replace("%chat_message%",""));
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(dir));
    }
    @Test void identicalLabelsReuseEntities() throws Exception {
        assertEquals(Gameplay.read(dir).hub().labels(),Gameplay.read(dir).hub().labels());
    }
    @Test void displayPlansValidatePagesReferencesAndIntervals() throws Exception {
        var path=dir.resolve("modules/hologram/config.yml");
        String config="""
                config-version: 1
                holograms:
                  fcl:hologram/test:
                    position: [8.5, 67, 10]
                    personal: true
                    right: "@next"
                    pages:
                      - lines:
                          - {frames: ["%player_name%", "%hologram_page%"], refresh: 200ms}
                          - {text: "%rank_name%", rank: {source: visits, position: 2}}
                      - lines: ["end"]
                """;
        Files.writeString(path,config);
        var label=Gameplay.read(dir).hub().labels().get("fcl:hologram/test");
        assertEquals(2,label.height());
        var frames=label.pages().getFirst().getFirst().frames();
        assertEquals(frames.at(0),frames.at(400));
        assertNotEquals(frames.at(0),frames.at(200));
        for (String invalid:java.util.List.of(config.replace("200ms","99ms"),config.replace("true","false"),
                config.replace("visits","unknown"),config.replace("@next","@typo"),
                config.replace("\"end\"","{item: fcl:item/navigator}"))) {
            Files.writeString(path,invalid);
            assertThrows(IllegalArgumentException.class,()->Gameplay.read(dir));
        }
    }
    @Test void tabSortCannotRepeatOrUseUnknownKeys() throws Exception {
        Path file=dir.resolve("modules/tablist/config.yml");
        String text=Files.readString(file);
        for (String sort:java.util.List.of("[name, -name]","[invalid]")) {
            Files.writeString(file,text+"\nsort: "+sort+"\n");
            assertThrows(IllegalArgumentException.class,()->Gameplay.read(dir));
        }
    }
}
