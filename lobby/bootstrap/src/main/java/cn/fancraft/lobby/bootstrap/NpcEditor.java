package cn.fancraft.lobby.bootstrap;

import net.minestom.server.coordinate.Pos;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class NpcEditor {
    static final String FILE="modules/npc/config.yml";
    private NpcEditor() {}

    // Use the already checked, immutable source. The complete candidate is compiled again before writing.
    @SuppressWarnings("unchecked")
    static ConfigFiles change(ConfigFiles original,String command,Pos at) {
        var args=command.strip().split("\\s+",3);
        if (args.length<2 || !args[1].matches("[a-z][a-z0-9_/-]{0,63}"))
            throw new IllegalArgumentException("请填写 NPC 短 ID，例如 guide");
        String id="fcl:npc/"+args[1];
        var options=new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setNestingDepthLimit(12);
        Map<String,Object> doc=new Yaml(new SafeConstructor(options)).load(original.files().get(FILE));
        var npcs=(Map<String,Map<String,Object>>)doc.get("npcs");
        var npc=npcs.get(id);
        if (args[0].equals("create")) {
            if (npc!=null) throw new IllegalArgumentException("NPC 已存在");
            npc=new LinkedHashMap<>();
            npc.put("type",args.length==3?args[2]:"mannequin");
            npc.put("name",args[1]);
            npc.put("distance",5);
            npc.put("cooldown","350ms");
            npcs.put(id,npc);
        } else if (npc==null) throw new IllegalArgumentException("NPC 不存在");
        String value=args.length==3?args[2]:null;
        if (value!=null && (value.length()>160 || value.chars().anyMatch(Character::isISOControl)))
            throw new IllegalArgumentException("参数无效或过长");
        switch (args[0]) {
            case "create","move" -> npc.put("position",List.of(at.x(),at.y(),at.z(),at.yaw()%360,at.pitch()));
            case "delete" -> {
                if (!"confirm".equals(value)) throw new IllegalArgumentException("删除请在 ID 后填写 confirm");
                npcs.remove(id);
            }
            case "name","look","glow" -> {
                if (value==null) throw new IllegalArgumentException("缺少新值");
                if (args[0].equals("glow") && value.equals("off")) npc.remove("glow");
                else npc.put(args[0],value);
            }
            case "poses" -> {
                if (value==null) throw new IllegalArgumentException("请提供姿态列表");
                if (value.equals("off")) npc.remove("poses");
                else npc.put("poses",List.of(value.split(",")));
            }
            case "skin" -> {
                if (value==null) throw new IllegalArgumentException("请提供玩家名或 png 文件名");
                if (value.equals("off")) npc.remove("skin");
                else npc.put("skin",Map.of(value.endsWith(".png")?"png":"name",value));
            }
            case "equip" -> {
                if (value==null) throw new IllegalArgumentException("需要装备槽及物品名");
                var pair=value.split("\\s+",2);
                if (pair.length!=2) throw new IllegalArgumentException("需要装备槽及物品名");
                var slots=(Map<String,Object>)npc.computeIfAbsent("equipment",ignored->new LinkedHashMap<>());
                if (pair[1].equals("off")) slots.remove(pair[0]);
                else slots.put(pair[0],pair[1]);
            }
            case "bind" -> {
                if (value==null) throw new IllegalArgumentException("需要触发器及动作组");
                String[] binding=value.split("\\s+",2);
                if (binding.length!=2 || !Set.of("left","right","click","shift-left","shift-right",
                        "first","enter","leave","stay","gaze","touch").contains(binding[0]))
                    throw new IllegalArgumentException("未知 NPC 触发器");
                if (binding[1].equals("off")) npc.remove(binding[0]);
                else npc.put(binding[0],binding[1]);
            }
            default -> throw new IllegalArgumentException("支持 list/create/move/name/look/glow/poses/skin/equip/bind/delete");
        }
        var out=new DumperOptions();
        out.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        out.setSplitLines(false);
        String source=new Yaml(out).dump(doc);
        if (source.getBytes(StandardCharsets.UTF_8).length>131072) throw new IllegalArgumentException("NPC 配置过大");
        var files=new HashMap<>(original.files());
        files.put(FILE,source);
        return new ConfigFiles(files);
    }
}
