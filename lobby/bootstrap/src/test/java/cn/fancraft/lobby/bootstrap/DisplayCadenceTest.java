package cn.fancraft.lobby.bootstrap;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DisplayCadenceTest {
    @Test void distributesFiftyViewersAcrossOneSecondWithoutSlowingFastAnimations() {
        int[] viewers=new int[10];
        for(int i=0;i<50;i++){
            int slot=i%10;
            viewers[(int)Displays.offset(slot,1000)/100]++;
            assertEquals(0,Displays.offset(slot,100));
            assertTrue(Displays.offset(slot,250)<250);
            assertTrue(Displays.offset(slot,60000)<1000);
        }
        for(int count:viewers) assertEquals(5,count);
    }
}
