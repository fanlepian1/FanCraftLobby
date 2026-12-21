package cn.fancraft.fabric;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServerMetricsTest {
    public static class Players {
        boolean enabled;
        public int method_14574() { return 3; }
        public int method_14592() { return 25; }
        public int getPlayerCount() { return 7; }
        public int getMaxPlayers() { return 70; }
        public boolean method_14614() { return enabled; }
    }
    public static class Legacy {
        Players players=new Players();
        public Players method_3760() { return players; }
        public float method_3830() { return 7.25f; }
    }
    public static class Intermediary extends Legacy {
        public float method_54832() { return 2.5f; }
    }
    public static class Official {
        public long getAverageTickTimeNanos() { return 1_234_567L; }
        public Players getPlayerList() { return new Players(); }
        public boolean isUsingWhitelist() { return true; }
    }
    public static class Incompatible {
        public int getAverageTickTimeNanos() { return 0; }
        public boolean isUsingWhitelist() { return false; }
    }
    @Test void convertsNanosWithoutRoundingToWholeMillis() throws Exception {
        var metrics=ServerMetrics.resolve(Official.class);
        assertEquals(1.234567,metrics.mspt(new Official()),1e-9);
        assertTrue(metrics.whitelisted(new Official()));
        assertEquals(7,metrics.online(new Official()));
        assertEquals(70,metrics.capacity(new Official()));
    }
    @Test void readsLiveWhitelistAndBothMillisecondMethods() throws Exception {
        var server=new Legacy();
        var metrics=ServerMetrics.resolve(Legacy.class);
        assertEquals(7.25,metrics.mspt(server));
        assertFalse(metrics.whitelisted(server));
        assertEquals(3,metrics.online(server));
        assertEquals(25,metrics.capacity(server));
        server.players=new Players();
        server.players.enabled=true;
        assertTrue(metrics.whitelisted(server));
        assertEquals(2.5,ServerMetrics.resolve(Intermediary.class).mspt(new Intermediary()));
    }
    @Test void rejectsChangedOrMissingSignaturesAtStartup() {
        assertThrows(NoSuchMethodException.class,()->ServerMetrics.resolve(Incompatible.class));
        assertThrows(NoSuchMethodException.class,()->ServerMetrics.resolve(Object.class));
    }
}
