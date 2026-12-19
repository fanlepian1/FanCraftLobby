package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.kernel.Sessions;
import cn.fancraft.lobby.services.SqliteStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class SessionsTest {
    @Test void oldConnectionCannotAffectRejoin(@TempDir Path dir) {
        UUID id=UUID.randomUUID();
        var before=new Object();
        var after=new Object();
        var clock=new AtomicLong();
        try (var store=new SqliteStore(dir.resolve("test.db"),128,5,false)) {
            var sessions=new Sessions<>(store,1,clock::get);
            assertTrue(sessions.reserve(id,before));
            assertFalse(sessions.reserve(id,after));
            assertFalse(sessions.reserve(UUID.randomUUID(),after));
            sessions.spawn(id,before,"Alex");
            clock.set(15_500_000);
            sessions.checkpoint();
            clock.set(20_100_000);
            sessions.leave(id,before);
            assertTrue(sessions.reserve(id,after));
            sessions.spawn(id,after,"Steve");
            assertFalse(sessions.current(id,before));
            sessions.leave(id,before);
            assertTrue(sessions.current(id,after));
            clock.set(50_100_000);
            sessions.close();
            assertFalse(sessions.reserve(id,before));
            var profile=store.lookup(id).join().orElseThrow();
            assertEquals(50,profile.totalMillis());
            assertEquals(2,profile.visits());
            assertEquals("Steve",profile.name());
        }
    }
}
