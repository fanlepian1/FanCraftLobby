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
        final Map<String,Object> input=new HashMap<>();
        final Set<String> granted=new HashSet<>();
        final List<Runnable> callbacks=new ArrayList<>();
        final List<String> effects=new ArrayList<>();
        @Override public boolean active() { return active; }
        @Override public boolean allowed(String permission) { return granted.contains(permission); }
        @Override public Object read(String key) { return key.equals("player_name")?"Alex":input.get(key); }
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

    @Test void renderSeparatesPlayerReadsFromActionStateAndDisplayOverrides() {
        var e=engine("fcl:action/main: ['message:hello']");
        var label=new Template("%player_name% %hologram_page% %ext_example%");
        assertFalse(label.needsRun());
        actor.input.put("ext_example","one");
        assertEquals("Alex 2 one",TEXT.serialize(e.render(label,Map.of("hologram_page",2))));
        actor.input.put("ext_example","two");
        assertEquals("Sam 1 two",TEXT.serialize(e.render(label,Map.of("player_name","Sam","hologram_page",1))));
        for(String key:List.of("time_HH","date_yyyy","var_global_x","argument","chat_message","interactions",
                "action_source","action_group","repeat_index","calc_total"))
            assertTrue(new Template("%"+key+"%").needsRun(),key);
        actor.input.put("time_HH","wrong");
        assertEquals("23 0",TEXT.serialize(e.render(new Template("%time_HH% %interactions%"))));
        assertTrue(actor.effects.isEmpty());
    }

    @Test void keyGrammarKeepsBoundsAndScopeRules() {
        var longest="a"+"0_".repeat(23)+"x";
        for(String key:List.of(longest,"a","a_1"))
            assertEquals(key,cn.fancraft.lobby.api.StoredValue.key(key));
        for(String bad:List.of(longest+"x","","_a","9","A","a.b","é","a\n","a-"))
            assertThrows(IllegalArgumentException.class,()->cn.fancraft.lobby.api.StoredValue.key(bad));
        for(String bad:List.of("","user","player.","bogus.x","session.x.z",".a"))
            assertThrows(IllegalArgumentException.class,()->Variables.Key.parse(bad));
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

    private Engine full(String yaml) {
        return new Engine(actor,new Variables(new HashMap<>(),Map.of(),(k,v)->{}),parse(yaml));
    }

    @Test void expressionsListsAndDerivedValuesRemainTyped() {
        var e=full("""
            derived:
              total: {op: add, args: [{read: var_session_score}, 5]}
              progress: {op: round, args: [{op: percent, args: [{read: calc_total}, 40]}]}
              display: {if: fcl:condition/active, then: {op: join, args: [{read: var_session_tags}, "/"]}, else: inactive}
            conditions:
              fcl:condition/active: {type: compare, key: var_session_enabled, value: true}
            actions:
              fcl:action/main:
                - {type: set, key: session.score, value: 7}
                - {type: subtract, key: session.score, value: 2}
                - {type: toggle, key: session.enabled}
                - {type: set, key: session.tags, value: [red, green]}
                - {type: discard, key: session.tags, value: green}
                - {type: append, key: session.tags, value: {op: lower, args: [{read: player_name}]}}
                - {type: require, condition: {type: compare, key: var_session_tags, op: contains, value: alex}}
                - "message:%calc_total% %calc_progress% %calc_display%"
                - {type: set, key: session.score, value: {read: calc_total}}
                - "message:%calc_total%"
            """);
        assertEquals(SUCCESS,e.start(ENTRY).join());
        assertEquals(List.of("message:10 25 red/alex","message:15"),actor.effects);
    }

    @Test void parametersAndLoopContextSurviveDelayWithoutLeaking() {
        var e=engine("""
            fcl:action/main:
              - type: repeat
                times: 2
                steps:
                  - {type: call, group: fcl:action/send, with: {read: repeat_index}}
              - "message:%argument%:%repeat_index%"
              - stop
              - "message:unexpected"
            fcl:action/send:
              condition: {type: compare, key: argument, op: between, value: [1, 2]}
              steps: ["delay:1t", "message:%action_source%:%argument%"]
            """);
        var result=e.start(ENTRY,false,"form","<green>raw");
        actor.resume();
        actor.resume();
        assertEquals(SUCCESS,result.join());
        assertEquals(List.of("message:form:1","message:form:2","message:<green>raw:0"),actor.effects);
    }

    @Test void typedArgumentsAndShortCircuitMissingValues() {
        var e=engine("""
            fcl:action/main:
              - type: require
                condition:
                  type: at-least
                  count: 2
                  conditions:
                    - {type: extension, provider: Missing, name: valid}
                    - {type: compare, left: {op: number, args: [{read: argument}]}, value: 9}
                    - {type: compare, key: player_name, op: equals-ignore-case, value: alex}
              - {type: require, condition: {type: time, timezone: "Asia/Shanghai", from: "07:00", until: "08:00"}}
              - {type: set, key: local.v, value: {op: substring, args: ["a🐱b", 1, 2]}}
              - "message:%var_local_v%"
            """);
        assertEquals(SUCCESS,e.start(ENTRY,false,"command","9").join());
        assertEquals(DENIED,e.start(ENTRY,false,"command","bad").join());
        assertEquals(List.of("message:🐱"),actor.effects);
    }

    @Test void waitTimeoutCancellationAndPermissionRevocation() {
        var e=engine("""
            fcl:action/main:
              permission: fcl.test
              steps:
                - type: wait-until
                  condition: {type: exists, key: var_global_ready}
                  timeout: 1s
                  interval: 100ms
                  on-timeout: ["message:late", stop]
                - "message:ready"
            fcl:action/unlock: [{type: set, key: global.ready, value: true}]
            """);
        actor.granted.add("fcl.test");
        var revoked=e.start(ENTRY);
        actor.granted.clear();
        actor.resume();
        assertEquals(DENIED,revoked.join());
        actor.granted.add("fcl.test");
        var expired=e.start(ENTRY);
        actor.clock+=1001;
        actor.resume();
        assertEquals(SUCCESS,expired.join());
        e.openMenu();
        var cancelled=e.start(ENTRY,true);
        e.closeMenu();
        assertEquals(CANCELLED,cancelled.join());
        var unlocked=e.start(ENTRY);
        e.start("fcl:action/unlock").join();
        actor.resume();
        assertEquals(SUCCESS,unlocked.join());
        assertEquals(List.of("message:late","message:ready"),actor.effects);
        assertEquals(0,e.pending());
        assertTrue(actor.callbacks.isEmpty());
    }

    @Test void invalidExpressionsAndCommandInjectionRejected() {
        for (String yaml:List.of(
                "derived: {a: {read: calc_b}, b: {read: calc_a}}",
                "derived: {a: {if: fcl:condition/a, then: true, else: false}}\nconditions: {fcl:condition/a: {type: exists, key: calc_a}}",
                "actions: {fcl:action/main: ['message:%calc_missing%']}",
                "actions: {fcl:action/main: ['proxy-command:server %argument%']}",
                "actions: {fcl:action/main: ['console-command:fcl maintenance on']}",
                "actions: {fcl:action/main: [{type: random, choices: [[stop]], weights: [0]}]}",
                "actions: {fcl:action/main: [{type: set, key: local.a, value: {op: add, args: [2]}}]}"))
            assertThrows(IllegalArgumentException.class,()->parse(yaml),yaml);
        var denied=engine("fcl:action/main: ['console-command:fcl diagnostics']");
        assertEquals(DENIED,denied.start(ENTRY).join());
        assertTrue(actor.effects.isEmpty());
    }

    @Test void expirationAndRejectedEffects() {
        var e=engine("""
            fcl:action/main:
              - {type: set, key: session.a, value: 42}
              - {type: expire, key: session.a, ttl: 1s}
              - {type: require, condition: {type: compare, left: {ttl: session.a}, value: 1000}}
              - {type: persist, key: session.a}
              - {type: require, condition: {type: compare, left: {ttl: session.a}, value: -1}}
              - type: extension
                provider: Missing
                name: test
                on-rejected: ["message:unavailable"]
                on-success: ["message:unexpected"]
              - {type: set, key: session.a, value: {op: divide, args: [1, 0]}}
              - "message:unexpected"
            """);
        assertEquals(DENIED,e.start(ENTRY).join());
        assertEquals("42",TEXT.serialize(e.render(new Template("%var_session_a%"))));
        assertEquals(List.of("message:unavailable"),actor.effects);
    }

    @Test void derivedCacheFollowsArgumentScopesAndRefreshesOnResume() {
        var e=full("""
            derived:
              incremented: {op: add, args: [{read: argument}, 1]}
            actions:
              fcl:action/main:
                - {type: call, group: fcl:action/child, with: {read: calc_incremented}}
                - "message:%calc_incremented%"
              fcl:action/child:
                condition: {type: compare, key: calc_incremented, value: 3}
                steps: ["delay:1t", "message:%calc_incremented%"]
            """);
        var result=e.start(ENTRY,false,"api",1L);
        assertFalse(result.isDone());
        actor.resume();
        assertEquals(SUCCESS,result.join());
        assertEquals(List.of("message:3","message:2"),actor.effects);
    }

    @Test void weightedRepeatAndCommandAuthorizationShareTheBudget() {
        var e=engine("""
            fcl:action/main:
              - type: random
                weights: [3]
                choices:
                  - [{type: player-command, command: hide, on-success: ["message:ok"]}]
              - type: repeat
                times: 32
                steps: [{type: repeat, times: 32, steps: [count]}]
            """);
        assertEquals(DENIED,e.start(ENTRY).join());
        actor.granted.add("fcl.action.player-command");
        assertEquals(LIMIT,e.start(ENTRY).join());
        assertEquals(List.of("player-command:hide","message:ok"),actor.effects);
    }

    @Test void playerRegionServerAndChatConditionsReadLiveData() {
        actor.input.putAll(Map.of("x",1,"y",63,"z",-5,"hand","fcl:item/ticket"));
        var e=full("""
            items:
              fcl:item/ticket: {material: stone}
            actions:
              fcl:action/main:
                condition:
                  type: and
                  conditions:
                    - {type: region, from: [2, 70, 0], to: [1, 63, -5]}
                    - {type: holding, item: fcl:item/ticket}
                    - {type: server-access, server: survival, state: READY}
                steps: ["message:enter"]
            """);
        assertEquals(DENIED,e.start(ENTRY).join());
        actor.input.put("server_survival_access","READY");
        assertEquals(SUCCESS,e.start(ENTRY).join());
        actor.input.put("z",-6);
        assertEquals(DENIED,e.start(ENTRY).join());
        assertEquals(List.of("message:enter"),actor.effects);
        var rule=new Conditions(Map.of(),Set.of()).compile(
                Map.of("type","compare","key","chat_message","op","starts-with","value","hello"),0);
        assertTrue(e.matches(rule,null,"hello world"));
        assertFalse(e.matches(rule,null,"no"));
        assertFalse(e.matches(rule));
    }
}
