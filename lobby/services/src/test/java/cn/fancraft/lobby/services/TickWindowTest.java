package cn.fancraft.lobby.services;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TickWindowTest {
    @Test void rollingPercentileSurvivesDrainAndEvictsOutliers() {
        var w=new TickWindow();
        assertTrue(Double.isNaN(w.summary().p99()));
        for (int i=0;i<12;i++) w.add(100);
        for (int i=12;i<1200;i++) w.add(40);
        assertEquals(40,w.summary().p99());
        assertFalse(w.summary().overloaded());
        w.drain();
        assertEquals(12,w.summary().over50());
        for (int i=0;i<13;i++) w.add(50);
        assertEquals(50,w.summary().p99());
        assertTrue(w.summary().overloaded());
        assertEquals(0,w.summary().over50());
        assertEquals(13,w.summary().over40());
        for (int i=0;i<1200;i++) w.add(1);
        assertEquals(1,w.summary().max());
        assertEquals(1200,w.summary().ticks());
        w.reset();
        assertEquals(0,w.summary().ticks());
    }
    @Test void phasesAreIndependentAndExceptionsPropagate() {
        var w=new TickWindow();
        var task=w.measure(TickWindow.Stage.DISPLAY,()->{throw new IllegalStateException();});
        assertThrows(IllegalStateException.class,task::run);
        assertFalse(w.phases().contains("displayMaxMs=0.0 "));
        w.drain();
        assertTrue(w.phases().contains("displayMaxMs=0.0 "));
    }
    @Test void boundsAndDrains() {
        var window=new TickWindow();
        for (double ms:new double[]{0,0.01,0.1,39.99,40,40.01,999,Double.NaN,-2}) window.add(ms);
        var first=window.drain();
        assertTrue(first.contains(" ticks=7 "));
        assertTrue(first.endsWith("maxMs=999.0 histogram=0:1,1:2,400:2,401:1,1000:1,"));
        var second=window.drain();
        assertTrue(second.contains(" ticks=0 "));
        assertTrue(second.endsWith(" totalMs=0.0 maxMs=0.0 histogram="));
    }
}
