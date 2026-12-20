package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.HubPlan;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.Point;
import net.minestom.server.dialog.*;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.item.*;
import net.minestom.server.network.packet.client.common.ClientCustomClickActionPacket;
import net.minestom.server.network.packet.client.play.*;
import net.minestom.server.network.packet.server.play.*;
import java.util.*;

final class InputForm {
    final HubPlan.Menu menu;
    final int slot;
    private final Point sign;
    private final Key key;
    String text="";

    InputForm(Player player,HubPlan.Menu menu,Component title) {
        this.menu=menu;
        slot=player.getHeldSlot();
        sign=player.getPosition().add(0,1,0).asBlockVec();
        key=Key.key("fcl","form/"+UUID.randomUUID());
        switch (menu.type()) {
            case "sign" -> {
                player.sendPacket(new BlockChangePacket(sign,Block.OAK_SIGN));
                player.sendPacket(new OpenSignEditorPacket(sign,true));
            }
            case "book" -> {
                sendBook(player);
                player.sendActionBar(Component.text("右键编辑书本，完成后提交"));
            }
            case "dialog" -> {
                var field=new DialogInput.Text("answer",200,Component.text("输入"),true,"",menu.form().limit(),null);
                var data=new DialogMetadata(title,null,true,false,DialogAfterAction.CLOSE,List.of(),List.of(field));
                var submit=new DialogActionButton(Component.text("提交"),null,120,
                        new DialogAction.DynamicCustom(key,CompoundBinaryTag.empty()));
                player.showDialog(new Dialog.Notice(data,submit));
            }
        }
    }
    void sendBook(Player player) {
        player.sendPacket(new SetPlayerInventorySlotPacket(slot,ItemStack.of(Material.WRITABLE_BOOK)));
    }
    void anvil(Inventory window) {
        window.setItemStack(0,ItemStack.of(Material.PAPER));
        window.setItemStack(2,ItemStack.of(Material.LIME_DYE).withCustomName(Component.text("确认")));
    }
    void restore(Player player) {
        if (!player.isOnline()) return;
        switch (menu.type()) {
            case "book" -> player.getInventory().update(player);
            case "dialog" -> player.closeDialog();
            case "sign" -> {
                var instance=player.getInstance();
                if (instance!=null && instance.isChunkLoaded(sign))
                    player.sendPacket(new BlockChangePacket(sign,instance.getBlock(sign)));
            }
        }
    }
    String accept(Object packet) {
        return switch (menu.type()) {
            case "anvil" -> {
                if (packet instanceof ClientNameItemPacket p) text=p.itemName();
                yield null;
            }
            case "book" -> packet instanceof ClientEditBookPacket p && p.slot()==slot?String.join("\n",p.pages()):null;
            case "sign" -> packet instanceof ClientUpdateSignPacket p && p.isFrontText() && sign.sameBlock(p.blockPosition())
                    ?String.join("\n",p.lines()).strip():null;
            case "dialog" -> packet instanceof ClientCustomClickActionPacket p && key.equals(p.key())
                    && p.payload() instanceof CompoundBinaryTag data?data.getString("answer",""):null;
            default -> null;
        };
    }
    boolean valid(String value) {
        if (value.isBlank() || value.length()>menu.form().limit() ||
                value.chars().anyMatch(c->Character.isISOControl(c) && c!='\n')) return false;
        return switch (menu.form().format()) {
            case "username" -> value.matches("[a-zA-Z0-9_]{1,16}");
            case "integer" -> value.matches("-?[0-9]{1,18}");
            default -> true;
        };
    }
}
