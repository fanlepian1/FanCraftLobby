package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.*;
import net.kyori.adventure.text.Component;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.*;
import net.minestom.server.item.ItemStack;
import net.minestom.server.network.packet.client.play.ClientClickWindowPacket;
import net.minestom.server.network.packet.server.play.WindowItemsPacket;
import net.minestom.server.tag.Tag;
import java.util.*;
import java.util.function.Predicate;

/** 每人独立的只读容器。窗口编号会循环，另发版本号，拒绝旧页面和旧布局的点击。 */
final class PlayerPanel {
    static final Tag<String> ID=Tag.String("fcl:item_id");
    private static final class Window extends Inventory {
        final int revision;
        final String id;
        final HubPlan.Menu menu;
        Window(String id,HubPlan.Menu menu,Component title,int revision) {
            super(switch (menu.type()) {
                case "hopper" -> InventoryType.HOPPER;
                case "dispenser" -> InventoryType.WINDOW_3X3;
                default -> InventoryType.valueOf("CHEST_"+(menu.size()/9)+"_ROW");
            },title);
            this.revision=revision;
            this.id=id;
            this.menu=menu;
        }
        @Override public void update(Player viewer) {
            viewer.sendPacket(new WindowItemsPacket(getWindowId(),revision,List.of(getItemStacks()),ItemStack.AIR));
        }
    }

    private final Player player;
    private final Engine engine;
    private final Predicate<String> allowed;
    private final ArrayDeque<String> history=new ArrayDeque<>();
    private HubPlan hub;
    private Window window;
    private long expires;
    private int revision;

    PlayerPanel(Player player,Engine engine,HubPlan hub,Predicate<String> allowed) {
        this.player=player;
        this.engine=engine;
        this.hub=hub;
        this.allowed=allowed;
        equip(true);
        player.setHeldItemSlot((byte)hub.selected());
    }
    void replace(HubPlan next,boolean invalidate) {
        if (invalidate || window!=null && !window.menu.equals(next.menus().get(window.id))) close();
        history.removeIf(id->!next.menus().containsKey(id));
        hub.hotbar().forEach((slot,id) -> {
            if (!next.hotbar().containsKey(slot) && id.equals(player.getInventory().getItemStack(slot).getTag(ID)))
                player.getInventory().setItemStack(slot,ItemStack.AIR);
        });
        hub=next;
        equip(true);
    }
    void equip(boolean redraw) {
        var inventory=player.getInventory();
        hub.hotbar().forEach((slot,id) -> {
            var current=inventory.getItemStack(slot);
            if (!redraw && id.equals(current.getTag(ID))) return;
            if (!current.isAir() && !id.equals(current.getTag(ID)) && current.getTag(ID)==null) return;
            ItemStack desired=Gameplay.stack(engine.item(id));
            if (!desired.equals(current)) inventory.setItemStack(slot,desired);
        });
    }

    boolean open(String id,boolean remember) {
        var menu=hub.menus().get(id);
        if (menu==null || menu.permission()!=null && !allowed.test(menu.permission())) return false;
        engine.openMenu();
        revision=revision%32767+1;
        var next=new Window(id,menu,engine.render(menu.title()),revision);
        menu.slots().forEach((index,icon) -> next.setItemStack(index,Gameplay.stack(engine.item(icon.item()))));
        if (!player.openInventory(next)) { close(); return false; }
        if (remember && window!=null && !window.id.equals(id)) {
            if (history.size()>=16) history.removeLast();
            history.addFirst(window.id);
        }
        window=next;
        expires=System.nanoTime()+menu.timeout()*1_000_000_000L;
        return true;
    }
    boolean back() {
        return open(history.isEmpty()?hub.main():history.removeFirst(),false);
    }
    boolean isOpen() { return window!=null; }
    void refresh() {
        if (window==null) return;
        window.menu.slots().forEach((index,icon) -> {
            var desired=Gameplay.stack(engine.item(icon.item()));
            if (!desired.equals(window.getItemStack(index))) window.setItemStack(index,desired);
        });
    }
    void tick() {
        if (window!=null && (System.nanoTime()>=expires || player.getOpenInventory()!=window)) close();
        equip(false);
    }
    void released(AbstractInventory inventory) {
        if (window!=null && window==inventory) {
            window=null;
            history.clear();
            engine.closeMenu();
        }
    }
    void close() {
        if (window==null) return;
        if (player.isOnline() && player.getOpenInventory()==window) player.closeInventory();
        released(window);
    }
    static String action(Map<String,String> actions,boolean right,boolean shift) {
        String side=right?"right":"left";
        return actions.getOrDefault(shift?"shift-"+side:side,actions.getOrDefault(side,actions.get("click")));
    }
    String select(ClientClickWindowPacket click) {
        if (window==null || window!=player.getOpenInventory() || click.windowId()!=window.getWindowId()
                || click.stateId()!=window.revision || System.nanoTime()>=expires
                || window.menu.permission()!=null && !allowed.test(window.menu.permission())) return null;
        boolean shift=click.clickType()==ClientClickWindowPacket.ClickType.QUICK_MOVE;
        if ((!shift && click.clickType()!=ClientClickWindowPacket.ClickType.PICKUP)
                || click.button()<0 || click.button()>1) return null;
        var icon=window.menu.slots().get((int)click.slot());
        return icon==null?null:action(icon.actions(),click.button()==1,shift);
    }
    void resync() {
        if (window!=null && window==player.getOpenInventory()) window.update(player);
        player.getInventory().update(player);
    }
}
