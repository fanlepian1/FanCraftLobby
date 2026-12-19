package cn.fancraft.lobby.engine;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static cn.fancraft.lobby.engine.Engine.Result.*;

class EngineTest {
    static final String ENTRY="fcl:action/main";
    private static final PlainTextComponentSerializer TEXT=PlainTextComponentSerializer.plainText();
    static final PlanLoader.Registry REGISTRY=new PlanLoader.Registry() {
        @Override public int stackLimit(String id) { return id.equals("stone")?64:0; }
        @Override public boolean sound(String id) { return id.equals("ui.button.click"); }
    };
    static Program parse(String doc) {
        return PlanLoader.parse("config-version: 1\ntimezone: UTC\n"+doc,REGISTRY);
    }

    private static final class Actor implements Engine.Actor {
        boolean active=true;
        long clock=Instant.parse("2026-12-18T23:30:00Z").toEpochMilli();
        final Set<String> granted=new HashSet<>();
        final List<Runnable> callbacks=new ArrayList<>();
        final List<String> effects=new ArrayList<>();
        @Override public boolean active() { return active; }
        @Override public boolean allowed(String permission) { return granted.contains(permission); }
        @Override public Object read(String key) { return key.equals("player_name")?"Alex":null; }
        @Override public long now() { return clock; }
        @Override public long nanos() { return clock*1_000_000; }
        @Override public boolean effect(String type,String target,Component message,Program.RenderedItem item) {
            effects.add(type+":"+(message==null?target:TEXT.serialize(message)));
            return true;
        }
        @Override public Runnable later(Engine.Delay delay,Runnable callback) {
            callbacks.add(callback);
            return () -> callbacks.remove(callback);
        }
        void resume() { callbacks.removeLast().run(); }
    }
    private final Actor actor=new Actor();
    private Engine engine(String actions) {
        return new Engine(actor,new Variables(new HashMap<>(),Map.of(),(k,v)->{}),parse("actions:\n"+actions.indent(2)));
    }

    @Test void twoFormsProduceIdenticalOrderedEffects() {
        var e=engine("""
            fcl:action/main:
              - "message:<green>Hi %player_name%"
              - "sound:UI_BUTTON_CLICK"
              - {type: message, text: "<green>Hi %player_name%"}
              - {type: sound, sound: ui.button.click}
            """);
        assertEquals(SUCCESS,e.start(ENTRY).join());
        assertEquals(List.of("message:Hi Alex","sound:ui.button.click","message:Hi Alex","sound:ui.button.click"),actor.effects);
    }

    @Test void unknownUnderNotCannotExecuteElse() {
        var e=engine("""
            fcl:action/main:
              - type: condition
                condition: {type: not, condition: {type: server-online, server: survival}}
                then: ["message:yes"]
                else: ["message:no"]
              - "message:fallthrough"
            """);
        assertEquals(DENIED,e.start(ENTRY).join());
        assertTrue(actor.effects.isEmpty());
    }

    @Test void crossMidnightAndCooldown() {
        var e=engine("""
            fcl:action/main:
              - type: condition
                condition:
                  type: and
                  conditions:
                    - {type: time, from: "22:00", until: "02:00"}
                    - {type: cooldown, key: click}
                then:
                  - {type: cooldown, key: click, duration: 1s}
                  - "message:yes"
                else: ["message:no"]
            """);
        e.start(ENTRY).join();
        e.start(ENTRY).join();
        actor.clock+=3_600_000;
        e.start(ENTRY).join();
        actor.clock+=7_200_000;
        e.start(ENTRY).join();
        assertEquals(List.of("message:yes","message:no","message:yes","message:no"),actor.effects);
    }

    @Test void delayedPermissionsAndSessionAreRechecked() {
        var e=engine("""
            fcl:action/main:
              permission: fcl.use
              steps: ["delay:2t", "message:reward"]
            """);
        assertEquals(DENIED,e.start(ENTRY).join());
        actor.granted.add("fcl.use");
        var result=e.start(ENTRY);
        actor.granted.clear();
        actor.resume();
        assertEquals(DENIED,result.join());
        actor.granted.add("fcl.use");
        var rejoin=e.start(ENTRY);
        actor.active=false;
        actor.resume();
        assertEquals(CANCELLED,rejoin.join());
        assertTrue(actor.effects.isEmpty());
        assertEquals(0,e.pending());
    }

    @Test void changingMenuOnlyCancelsItsOwnDelayedChain() {
        var e=engine("fcl:action/main: ['delay:1t','message:done']");
        e.openMenu();
        var outside=e.start(ENTRY);
        var menu=e.start(ENTRY,true);
        e.openMenu();
        assertEquals(CANCELLED,menu.join());
        assertEquals(1,e.pending());
        actor.resume();
        assertEquals(SUCCESS,outside.join());
        assertEquals(List.of("message:done"),actor.effects);
    }

    @Test void timeoutCancelAndPerPlayerLimit() {
        var e=engine("fcl:action/main: ['delay:1t','message:no']");
        var timeout=e.start(ENTRY);
        actor.clock+=60_000;
        actor.resume();
        assertEquals(TIMEOUT,timeout.join());
        assertEquals(0,actor.callbacks.size());
        var first=e.start(ENTRY);
        for (int i=1;i<32;i++) e.start(ENTRY);
        assertEquals(LIMIT,e.start(ENTRY).join());
        assertEquals(32,e.pending());
        e.close();
        assertEquals(CANCELLED,first.join());
        assertEquals(0,actor.callbacks.size());
        assertTrue(actor.effects.isEmpty());
    }

    @Test void groupAndBranchShareBudget() {
        var e=engine("fcl:action/main: ['call:fcl:action/sub','call:fcl:action/sub']\n"+
                "fcl:action/sub:\n"+"  - 'message:x'\n".repeat(70));
        assertEquals(LIMIT,e.start(ENTRY).join());
        assertEquals(126,actor.effects.size());
    }

    @Test void compilationRejectsInvalidReferencesAndParameters() {
        for (String doc:List.of(
                "actions: {fcl:action/a: ['call:fcl:action/a']}",
                "actions: {fcl:action/a: ['give:fcl:item/missing']}",
                "actions: {fcl:action/a: ['connect:%player_name%']}",
                "actions: {fcl:action/a: ['console-command:op Alex']}",
                "actions: {fcl:action/a: ['delay:61s']}",
                "actions: {fcl:action/a: [{type: message, text: ok, typo: 3}]}",
                "actions: {fcl:action/a: ['message:%player_typo%']}",
                "conditions: {fcl:condition/a: fcl:condition/a}",
                "items: {fcl:item/a: {extends: fcl:item/a}}",
                "items: {fcl:item/a: {material: missing}}",
                "items: {fcl:item/a: {material: stone, use: fcl:action/none}}"))
            assertThrows(IllegalArgumentException.class,()->parse(doc),doc);
    }

    @Test void injectionIsLiteralAndLegacyIsSeparate() {
        String value="<click:run_command:'/op Alex'>%player_uuid%</click>";
        for (String format:List.of("<gold>","legacy:&6","plain:")) {
            var rendered=new Template(format+"%player_name%").render(k -> value);
            assertEquals(value,TEXT.serialize(rendered));
            assertNoClick(rendered);
        }
        assertThrows(IllegalArgumentException.class,()->new Template("<click:run_command:'/x %player_name%'>x"));
        assertEquals("<red>x",TEXT.serialize(new Template("legacy:&a<red>x").render(k -> null)));
    }
    private void assertNoClick(Component c) {
        assertNull(c.clickEvent());
        c.children().forEach(this::assertNoClick);
    }

    @Test void inheritedItemRendersPerObserverAndFallsBackSafely() {
        var p=parse("""
            items:
              fcl:item/base: {material: STONE, name: "%player_name%", glow: true}
              fcl:item/child: {extends: fcl:item/base, amount: "%player_visits%"}
            """);
        var item=p.items().get("fcl:item/child");
        var first=item.render(k -> k.equals("player_name")?"Alex":128);
        var second=item.render(k -> k.equals("player_name")?"Sam":2);
        assertEquals(1,first.count());
        assertTrue(TEXT.serialize(first.lore().getFirst()).contains("128"));
        assertTrue(first.glow());
        assertEquals(2,second.count());
        assertEquals("Alex",TEXT.serialize(first.name()));
        assertEquals("Sam",TEXT.serialize(second.name()));
    }
}
