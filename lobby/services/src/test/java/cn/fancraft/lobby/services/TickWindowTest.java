package cn.fancraft.lobby.services;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TickWindowTest {
    @Test void boundsAndDrains() {
        var window=new TickWindow();
        for (double ms:new double[]{0,0.01,0.1,39.99,40,40.01,999,Double.NaN,-2}) window.add(ms);
        var first=window.drain();
        assertTrue(first.contains(" ticks=7 "));
        assertTrue(first.endsWith("maxMs=999.0 histogram=0:1,1:2,400:2,401:1,1000:1,"));
        assertTrue(window.drain().endsWith(" ticks=0 totalMs=0.0 maxMs=0.0 histogram="));
    }
}
