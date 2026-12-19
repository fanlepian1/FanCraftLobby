package cn.fancraft.lobby.services;

import cn.fancraft.lobby.api.StoredValue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletionException;
import static org.junit.jupiter.api.Assertions.*;

class SqliteStoreTest {
    @TempDir Path dir;
    private Path file() { return dir.resolve("test.db"); }
    private SqliteStore open(boolean recovery) { return new SqliteStore(file(),512,5,recovery); }

    @Test void typedPlayerVariablesSurviveReopenExpireAndDelete() {
        UUID id=UUID.randomUUID(),other=UUID.randomUUID();
        var values=List.of("yes",42L,3.5,true,List.of("foo",23L,false));
        try (var db=open(false)) {
            db.enter(id,"Alex",0).join();
            for (int i=0;i<values.size();i++) db.variable(id,"key"+i,new StoredValue(values.get(i),i==0?10:0));
            assertTrue(db.variables(other,1).join().isEmpty());
        }
        try (var db=open(true)) {
            var loaded=db.variables(id,1).join();
            for (int i=0;i<values.size();i++) assertEquals(values.get(i),loaded.get("key"+i).value());
            db.variable(id,"key1",null);
            var remaining=db.variables(id,10).join();
            assertEquals(3,remaining.size());
            assertFalse(remaining.containsKey("key0"));
            assertFalse(remaining.containsKey("key1"));
        }
    }

    @Test void lastServerPersistsAcrossVisits() {
        UUID id=UUID.randomUUID();
        try (var db=open(false)) {
            assertNull(db.enter(id,"Alex",1).join().lastServer());
            db.lastServer(id,"survival").join();
        }
        try (var db=open(true)) {
            assertEquals("survival",db.lookup(id).join().orElseThrow().lastServer());
            assertEquals("survival",db.enter(id,"Alex",2).join().lastServer());
        }
    }

    @Test void uuidNotNameIdentifiesPlayerAndStopDrainsQueue() {
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        try (var store=open(false)) {
            assertTrue(store.lookup(a).join().isEmpty());
            store.enter(a,"Test",100);
            store.enter(b,"Test",200);
            store.enter(a,"Renamed",300);
            for (int i=0;i<200;i++) store.addTime(a,10);
        }
        try (var store=open(true)) {
            var profile=store.lookup(a).join().orElseThrow();
            assertEquals("Renamed",profile.name());
            assertEquals(2,profile.visits());
            assertEquals(100,profile.firstJoin());
            assertEquals(300,profile.lastJoin());
            assertEquals(2000,profile.totalMillis());
            assertEquals(0,store.lookup(b).join().orElseThrow().totalMillis());
        }
    }

    @Test void failureRejectsFurtherWorkAndCleanShutdownClaim() {
        var store=open(false);
        assertThrows(CompletionException.class,()->store.addTime(UUID.randomUUID(),1).join());
        assertFalse(store.healthy());
        assertThrows(CompletionException.class,()->store.flush().join());
        assertThrows(IllegalStateException.class,store::close);
        assertThrows(CompletionException.class,()->store.lookup(UUID.randomUUID()).join());
    }

    @Test void futureSchemaNeverDowngraded() throws SQLException {
        var url="jdbc:sqlite:"+file();
        try (var db=DriverManager.getConnection(url); var s=db.createStatement()) {
            s.execute("PRAGMA user_version=42");
        }
        assertThrows(RuntimeException.class,()->open(true));
        try (var db=DriverManager.getConnection(url); var s=db.createStatement();
             var version=s.executeQuery("PRAGMA user_version")) {
            assertTrue(version.next());
            assertEquals(42,version.getInt(1));
        }
    }

    @Test void brokenFileIsNotReplaced() throws Exception {
        String data="Not a SQLite database".repeat(32);
        Files.writeString(file(),data);
        assertThrows(RuntimeException.class,()->open(true));
        assertEquals(data,Files.readString(file()));
    }
}
