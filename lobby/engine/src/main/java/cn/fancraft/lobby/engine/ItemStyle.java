package cn.fancraft.lobby.engine;

import java.util.*;

public record ItemStyle(String owner,UUID uuid,String textures,Integer dye,Map<String,Integer> enchantments,
                        boolean unbreakable,boolean hideAttributes,boolean hideTooltip,String held,long cooldown) {
    static ItemStyle parse(Fields f,String material,String held) {
        String name=null,texture=null;
        UUID uuid=null;
        if (f.has("head")) {
            if (!Set.of("minecraft:player_head","player_head").contains(material)) throw f.bad("head 仅用于 player_head");
            var h=new Fields(f.take("head"),"head");
            if (h.has("uuid")) {
                String raw=h.string("uuid");
                uuid=UUID.fromString(raw);
                if (!uuid.toString().equalsIgnoreCase(raw)) throw h.bad("UUID 格式错误");
            } else if (h.has("name")) {
                name=h.string("name");
                if (!name.matches("[A-Za-z0-9_]{1,16}")) throw h.bad("玩家名称无效");
            } else {
                texture=h.string("textures");
                var json=new String(Base64.getDecoder().decode(texture),java.nio.charset.StandardCharsets.UTF_8);
                if (!json.contains("textures.minecraft.net/texture/") || !json.contains("\"SKIN\""))
                    throw h.bad("需要 Minecraft 皮肤纹理");
            }
            h.done();
        }
        Integer dye=null;
        if (f.has("dye")) {
            String rgb=f.string("dye");
            if (!rgb.matches("#[a-fA-F0-9]{6}")) throw f.bad("颜色格式 #RRGGBB");
            dye=Integer.parseInt(rgb.substring(1),16);
        }
        var enchant=new HashMap<String,Integer>();
        if (f.has("enchantments")) new Fields(f.take("enchantments"),"enchantments").all().forEach((key,value)->{
            String id=key.replaceFirst("^minecraft:","");
            if (!(value instanceof Integer n) || n<1 || n>255 || enchant.put(id,n)!=null)
                throw f.bad("附魔重复或等级超出 1～255 "+key);
        });
        long cooldown=f.has("cooldown")?f.millis("cooldown"):0;
        return new ItemStyle(name,uuid,texture,dye,Map.copyOf(enchant),f.flag("unbreakable"),
                f.flag("hide-attributes"),f.flag("hide-tooltip"),held,cooldown);
    }
}
