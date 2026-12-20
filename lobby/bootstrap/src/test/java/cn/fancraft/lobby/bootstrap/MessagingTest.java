package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.MessagePlan;
import cn.fancraft.lobby.services.Settings;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class MessagingTest {
    @TempDir Path dir;
    @BeforeEach void init() throws Exception {
        Settings.initialize(dir);
        Gameplay.initialize(dir);
    }
    @Test void localizesAndSelectsOnlyTheConfiguredMinute() throws Exception {
        var source="""
                config-version: 1
                locale: zh_cn
                timezone: Asia/Shanghai
                messages:
                  - id: holiday
                    text: "节日快乐"
                    translations: {en: "Happy holidays", en_gb: "Greetings"}
                schedule:
                  - {message: holiday, at: "08:05", date: "2026-12-25", day: friday}
                """;
        Files.writeString(dir.resolve("modules/announcement/config.yml"),source);
        var plan=Gameplay.read(dir).features().messages();
        var rule=plan.schedule().getFirst();
        var time=Instant.parse("2026-12-25T00:05:20Z").atZone(plan.zone());
        assertTrue(rule.matches(time));
        assertFalse(rule.matches(time.plusMinutes(1)));
        assertFalse(rule.matches(time.plusWeeks(1)));
        var text=plan.notices().get("holiday").text();
        assertSame(text.get("en"),MessagePlan.localize(text,"en_us",plan.locale()));
        assertSame(text.get("en_gb"),MessagePlan.localize(text,"en_gb",plan.locale()));
        assertSame(text.get(""),MessagePlan.localize(text,"de",plan.locale()));
    }
    @Test void queueCoalescesBoundsOrdersAndExpires() {
        var lane=new Bulletins.Lane();
        for (int i=0;i<8;i++) {
            var msg=new MessagePlan.Notice("id"+i,"bossbar",Map.of(),i,1000,false,null,null,null);
            assertEquals(i<6,lane.enqueue(msg,0));
        }
        assertEquals(6,lane.waiting.size());
        assertEquals("id7",lane.waiting.getFirst().notice().id());
        assertEquals("id2",lane.waiting.getLast().notice().id());
        var best=lane.waiting.getFirst().notice();
        assertTrue(lane.enqueue(best,1));
        assertEquals(6,lane.waiting.size());
        lane.enqueue(best,30001);
        assertEquals(1,lane.waiting.size());
    }
    @Test void deniesUnknownReferencesAndMessageActionRecursion() throws Exception {
        var file=dir.resolve("modules/announcement/config.yml");
        String base="config-version: 1\nmessages: [{id: news, text: welcome}]\n";
        for (String bad:List.of("interval: 20ms","rotation: [missing]","rotation: [news, news]",
                "schedule: [{message: news, at: \"25:00\"}]","locale: .invalid")) {
            Files.writeString(file,base+bad);
            assertThrows(IllegalArgumentException.class,()->Gameplay.read(dir));
        }
        Files.writeString(dir.resolve("modules/shared/news.yml"),
                "config-version: 1\nactions:\n  fcl:action/test: [{type: notice, id: news}]\n");
        Files.writeString(file,base);
        assertNotNull(Gameplay.read(dir));
        Files.writeString(file,base.replace("text: welcome","text: welcome, action: fcl:action/test"));
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(dir));
        Files.writeString(file,base.replace("id: news","id: other"));
        assertThrows(IllegalArgumentException.class,()->Gameplay.read(dir));
    }
    @Test void validatesChannelsAndNormalizesFilterKeys() throws Exception {
        assertEquals("spam",MessagePlan.normalize(" Ｓ p\u200BＡＭ "));
        Path path=dir.resolve("modules/chat/config.yml");
        String base=Files.readString(path);
        for (String name:List.of("local","staff","global, radius: 2","global, format: \"%player_title% %chat_message%\"")) {
            Files.writeString(path,base+"\n  - {id: "+name+"}\n");
            assertThrows(IllegalArgumentException.class,()->Gameplay.read(dir));
        }
    }
}
