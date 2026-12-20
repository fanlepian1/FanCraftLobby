package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.*;
import cn.fancraft.lobby.services.Settings;
import net.minestom.server.coordinate.Pos;
import java.nio.file.*;
import java.time.Instant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class TravelTest {
    @TempDir Path dir;
    @BeforeEach void init() throws Exception { Settings.initialize(dir); Gameplay.initialize(dir); }
    private Path file(String name) { return dir.resolve("modules/"+name+"/config.yml"); }
    private void write(String name,String body) throws Exception { Files.writeString(file(name),"config-version: 1\n"+body); }
    private TravelPlan read() throws Exception { return Gameplay.read(dir).travel(); }
    @Test void legacyDirectoriesRemainValid() throws Exception {
        for (var key:java.util.List.of("travel","region","movement")) Files.delete(file(key));
        var plan=read();
        assertTrue(plan.regions().areas().isEmpty());
        assertEquals("legacy",plan.arrival().mode());
        assertFalse(plan.movement().doubleJump());
        assertNull(plan.bar());
    }
    @Test void signedChunksAndGeometry() throws Exception {
        write("region","""
                regions:
                  bottom: {min: [-18,64,-18], max: [-12,69,-12]}
                  lake: {type: cylinder, center: [-16,64,-16], radius: 3, height: 4, priority: 2}
                  alpha: {type: sphere, center: [-16,65,-16], radius: 2, priority: 2}
                  deck: {type: polygon, points: [[-18,-18],[-12,-18],[-18,-12]], min-y: 64, max-y: 68}
                """);
        var index=read().regions();
        assertEquals(java.util.List.of("alpha","lake","bottom","deck"),index.at(-16,65,-16).stream().map(RegionIndex.Area::id).toList());
        assertEquals(1,index.at(-12,65,-12).size());
        assertEquals(2,index.at(-16.01,68,-16).stream().filter(a->!a.id().equals("deck")).count());
        assertTrue(index.at(-16,70,-16).isEmpty());
        assertTrue(index.areas().get("deck").shape().contains(-15,65,-15));
    }
    @Test void invalidReferencesAndUnsafeRegionsRejected() throws Exception {
        for (String cfg:new String[]{"min: [4,60,4], max: [11,70,11], permission: fcl.x",
                "min: [12,64,12], max: [16,68,16], enter: missing",
                "min: [12,64,12], max: [16,68,16], portal: {type: warp, target: missing}",
                "type: sphere, center: [20,64,20], radius: -1",
                "type: polygon, points: [[0,0],[1,1],[2,2]], min-y: 0, max-y: 90",
                "min: [-90,60,4], max: [11,70,11]"}) {
            write("region","regions: {entry: {"+cfg+"}}");
            assertThrows(IllegalArgumentException.class,this::read,cfg);
        }
    }
    @Test void travelAndMovementValidation() throws Exception {
        write("travel","""
                warps:
                  market: {position: [1,65,6], permission: fcl.market}
                arrival: {mode: weighted, weights: {market: 3}, returns: {survival: market}}
                """);
        assertEquals(3,read().arrival().weights().get("market"));
        write("movement","double-jump: {enabled: true, up: 30}\npads: [{position: [1,64,5]}]");
        assertEquals(1,read().movement().pads().size());
        write("movement","double-jump: {enabled: true, up: 31}");
        assertThrows(IllegalArgumentException.class,this::read);
        write("movement","walk-speed: 0.1");
        write("travel","arrival: {mode: weighted, weights: {unknown: 3}}");
        assertThrows(IllegalArgumentException.class,this::read);
    }
    @Test void editingKeepsPermissionAndValidatesActionReferences() throws Exception {
        write("travel","warps: {west: {position: [4,65,8], permission: fcl.west}}");
        Files.writeString(dir.resolve("modules/shared/t.yml"),"config-version: 1\nactions: {fcl:action/t: [\"warp:west\"]}");
        var disk=ConfigFiles.capture(dir);
        var changed=NpcEditor.warp(disk,"setwarp west",new Pos(6,65,8));
        assertEquals("fcl.west",changed.validate().content().travel().warps().get("west").permission());
        var removed=NpcEditor.warp(disk,"delwarp west confirm",Pos.ZERO);
        assertThrows(IllegalArgumentException.class,removed::validate);
        assertThrows(IllegalArgumentException.class,()->NpcEditor.warp(disk,"delwarp west",Pos.ZERO));
        var region=NpcEditor.region(disk,"create west",new Pos(6,65,8),new Pos(2,65,6));
        assertEquals("west",region.validate().content().travel().regions().at(4,65.5,7).getFirst().id());
    }
    @Test void dailyWeatherWrapsMidnight() throws Exception {
        var file=file("time");
        var text=Files.readString(file);
        Files.writeString(file,text+"\nweather-schedule:\n  - {at: '06:00', weather: clear}\n  - {at: '21:00', weather: rain}\n");
        var clock=Gameplay.read(dir).features().clock();
        assertEquals("rain",clock.weatherAt(Instant.parse("2026-06-01T18:00:00Z")));
        assertEquals("clear",clock.weatherAt(Instant.parse("2026-06-01T01:00:00Z")));
    }
    @Test void subcommandsAreChecked() throws Exception {
        var file=file("command");
        var cfg=Files.readString(file);
        Files.writeString(file,cfg.replace("  - name: hub","  - name: hub\n    subcommands: {select: fcl:action/servers}"));
        assertEquals("fcl:action/servers",Gameplay.read(dir).features().commands().get("hub").subcommands().get("select"));
        Files.writeString(file,Files.readString(file).replace("select: fcl:action/servers","select: missing"));
        assertThrows(IllegalArgumentException.class,this::read);
    }
}
