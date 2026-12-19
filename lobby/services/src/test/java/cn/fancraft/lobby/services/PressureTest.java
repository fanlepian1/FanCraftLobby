package cn.fancraft.lobby.services;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PressureTest {
    @Test void slowDownOnlyAfterSustainedPressureRecoverInSteps() {
        var p=new Pressure();
        for (int i=0;i<2;i++) assertFalse(p.sample(390L<<20,20,1,0,100));
        assertFalse(p.sample(200L<<20,20,1,0,100));
        for (int i=0;i<3;i++) p.sample(200L<<20,18,1,0,100);
        assertEquals(1,p.level());
        for (int i=0;i<3;i++) p.sample(200L<<20,20,1,80,100);
        assertEquals(2,p.level());
        for (int i=0;i<6;i++) p.sample(360L<<20,20,1,0,100);
        assertEquals(2,p.level());
        for (int i=0;i<6;i++) p.sample(200L<<20,20,1,0,100);
        assertEquals(1,p.level());
        for (int i=0;i<6;i++) p.sample(200L<<20,20,1,0,100);
        assertEquals(0,p.level());
        assertEquals(390L<<20,p.peak());
    }
}
