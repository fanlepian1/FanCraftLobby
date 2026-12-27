package cn.fancraft.lobby.bootstrap;

import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.network.packet.client.play.ClientClickWindowPacket;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PanelClickTest {
    private static ClientClickWindowPacket click(int state,Map<Short,ItemStack.Hash> changes,ItemStack.Hash cursor) {
        return new ClientClickWindowPacket(1,state,(short)11,(byte)0,
                ClientClickWindowPacket.ClickType.PICKUP,changes,cursor);
    }

    @Test void acceptsOnlyStrippedProxyClicks() {
        var empty=ItemStack.Hash.AIR;
        var via=click(-1,Map.of(),empty);
        assertTrue(PlayerPanel.strippedClick(via,true));
        assertFalse(PlayerPanel.strippedClick(via,false));
        for (int state:new int[]{-2,0,1,32767})
            assertFalse(PlayerPanel.strippedClick(click(state,Map.of(),empty),true));
        assertFalse(PlayerPanel.strippedClick(click(-1,Map.of((short)11,empty),empty),true));
        var item=ItemStack.Hash.of(ItemStack.of(Material.STONE));
        assertFalse(PlayerPanel.strippedClick(click(-1,Map.of(),item),true));
    }
}
