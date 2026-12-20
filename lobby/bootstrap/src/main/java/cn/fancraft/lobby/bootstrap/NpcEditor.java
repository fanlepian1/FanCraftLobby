package cn.fancraft.lobby.bootstrap;

import net.minestom.server.coordinate.Pos;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class NpcEditor {
    static final String FILE="modules/npc/config.yml";
    private NpcEditor() {}

    @SuppressWarnings("unchecked")
    static ConfigFiles warp(ConfigFiles original,String command,Pos at) {
        var args=command.strip().split(" +");
        if (args.length<2 || !args[1].matches("[a-z][a-z0-9_-]{0,31}"))
            throw new IllegalArgumentException("请填写传送点 ID");
        String path="modules/travel/config.yml";
        var yaml=new Yaml(new SafeConstructor(new LoaderOptions()));
        Map<String,Object> doc=yaml.load(original.files().getOrDefault(path,"config-version: 1"));
        var warps=(Map<String,Map<String,Object>>)doc.computeIfAbsent("warps",key->new LinkedHashMap<>());
        if (args[0].equals("setwarp") && args.length==2)
            warps.computeIfAbsent(args[1],key->new LinkedHashMap<>()).put("position",List.of(at.x(),at.y(),at.z(),at.yaw()%360,at.pitch()));
        else if (args[0].equals("delwarp") && args.length==3 && args[2].equals("confirm")) {
            if (warps.remove(args[1])==null) throw new IllegalArgumentException("传送点不存在");
        } else throw new IllegalArgumentException("/setwarp <id> 或 /delwarp <id> confirm");
        return save(original,doc,path);
    }
    @SuppressWarnings("unchecked")
    static ConfigFiles region(ConfigFiles original,String command,Pos first,Pos last) {
        var args=command.strip().split(" +");
        if (args.length<2 || !args[1].matches("[a-z][a-z0-9_-]{0,31}")) throw new IllegalArgumentException("无效区域 ID");
        String path="modules/region/config.yml";
        Map<String,Object> doc=new Yaml(new SafeConstructor(new LoaderOptions())).load(original.files().getOrDefault(path,"config-version: 1"));
        var regions=(Map<String,Object>)doc.computeIfAbsent("regions",key->new LinkedHashMap<>());
        if (args[0].equals("create") && args.length==2) {
            if (first==null) throw new IllegalArgumentException("先执行 /fcl region pos1");
            var min=List.of(Math.min(first.blockX(),last.blockX()),Math.min(first.blockY(),last.blockY()),Math.min(first.blockZ(),last.blockZ()));
            var max=List.of(Math.max(first.blockX(),last.blockX())+.999,Math.max(first.blockY(),last.blockY())+.999,Math.max(first.blockZ(),last.blockZ())+.999);
            if (regions.putIfAbsent(args[1],Map.of("min",min,"max",max))!=null) throw new IllegalArgumentException("区域已存在");
        } else if (args[0].equals("delete") && args.length==3 && args[2].equals("confirm")) {
            if (regions.remove(args[1])==null) throw new IllegalArgumentException("区域不存在");
        } else throw new IllegalArgumentException("create <id> 或 delete <id> confirm");
        return save(original,doc,path);
    }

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
        return save(original,doc,FILE);
    }
    private static ConfigFiles save(ConfigFiles original,Map<String,Object> doc,String path) {
        var out=new DumperOptions();
        out.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        out.setSplitLines(false);
        String source=new Yaml(out).dump(doc);
        if (source.getBytes(StandardCharsets.UTF_8).length>131072) throw new IllegalArgumentException("配置过大");
        var files=new HashMap<>(original.files());
        files.put(path,source);
        return new ConfigFiles(files);
    }
}
