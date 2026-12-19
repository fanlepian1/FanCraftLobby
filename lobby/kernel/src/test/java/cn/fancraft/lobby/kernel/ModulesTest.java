package cn.fancraft.lobby.kernel;

import cn.fancraft.lobby.api.ModuleSpec;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ModulesTest {
    private final EventBus events=new EventBus();
    private final Modules modules=new Modules(events,2);

    private ModuleSpec spec(String id,String... required) {
        return new ModuleSpec(id,Set.of(required),Set.of(),false);
    }

    @Test void dependencyOrderAndReverseCleanup() {
        var log=new ArrayList<String>();
        modules.register(spec("b","a"),c -> {
            log.add("b");
            c.own("task",()->log.add("-b"));
        });
        modules.register(spec("a"),c -> {
            log.add("a");
            c.own("task",()->log.add("-a"));
        });
        modules.start(Set.of());
        assertThrows(IllegalStateException.class,()->modules.disable("a"));
        modules.close();
        modules.close();
        assertEquals(List.of("a","b","-b","-a"),log);
    }

    @Test void cyclePathAndMissingDependencies() {
        modules.register(spec("a","b"),c -> fail());
        modules.register(spec("b","a"),c -> fail());
        var ex=assertThrows(IllegalStateException.class,()->modules.start(Set.of()));
        assertTrue(ex.getMessage().contains("a -> b -> a"));
        try (var other=new Modules(events,1)) {
            other.register(spec("required","missing"),c -> fail());
            other.register(new ModuleSpec("soft",Set.of(),Set.of("missing"),false),c -> {});
            other.start(Set.of());
            assertEquals(Modules.State.FAILED,other.status().getFirst().state());
            assertEquals(Modules.State.DEGRADED,other.status().getLast().state());
        }
    }

    @Test void failedEssentialRollsBackAllRegistrations() {
        modules.register(spec("a"),c -> c.on(String.class,s -> fail()));
        modules.register(new ModuleSpec("core",Set.of(),Set.of(),true),c -> {
            c.on(Integer.class,i -> fail());
            throw new IllegalStateException("init");
        });
        assertThrows(IllegalStateException.class,()->modules.start(Set.of()));
        assertEquals(0,events.size());
    }

    @Test void failureCircuitIsolatesDependents() {
        var count=new AtomicInteger();
        modules.register(spec("a"),c -> c.on(String.class,s -> {throw new IllegalStateException();}));
        modules.register(spec("b","a"),c -> c.on(String.class,s -> count.incrementAndGet()));
        modules.register(new ModuleSpec("soft",Set.of(),Set.of("a"),false),c -> {});
        modules.start(Set.of());
        events.publish("one");
        events.publish("two");
        assertEquals(1,count.get());
        assertEquals(0,events.size());
        assertEquals(Modules.State.DEGRADED,modules.status().getLast().state());
        modules.enable("a");
        assertEquals(Modules.State.RUNNING,modules.status().getLast().state());
        modules.close();
    }

    @Test void repeatedToggleNeverDuplicatesCallbacks() {
        var calls=new AtomicInteger();
        modules.register(spec("a"),c -> c.on(Integer.class,i -> calls.incrementAndGet()));
        modules.start(Set.of("a"));
        for (int i=0;i<100;i++) {
            modules.enable("a");
            modules.enable("a");
            events.publish(1);
            modules.disable("a");
            events.publish(2);
            assertEquals(0,events.size());
        }
        assertEquals(100,calls.get());
        modules.close();
    }

    @Test void staleContextCannotLeakIntoNewActivation() {
        var generations=new ArrayList<Modules.Context>();
        modules.register(spec("a"),generations::add);
        modules.start(Set.of());
        modules.disable("a");
        modules.enable("a");
        var old=generations.getFirst();
        assertThrows(IllegalStateException.class,()->old.on(Integer.class,n -> fail()));
        assertEquals(0,events.size());
        modules.close();
    }

    @Test void cleanupContinuesOnFailureAndRejectsLateRegistrations() {
        var scope=new ResourceScope();
        var calls=new AtomicInteger();
        scope.own("task",calls::incrementAndGet);
        scope.own("task",()->{throw new IllegalStateException();});
        assertThrows(IllegalStateException.class,scope::close);
        assertThrows(IllegalStateException.class,()->events.listen(scope,String.class,s -> fail()));
        assertEquals(0,events.size());
        assertEquals(1,calls.get());
    }
}
