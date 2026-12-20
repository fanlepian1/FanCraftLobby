package cn.fancraft.lobby.engine;

import java.util.*;
import static cn.fancraft.lobby.engine.HubPlan.*;

public record NpcStyle(Map<String,String> equipment,String glow,String display,String look,double range,
                       List<String> poses,long interval,List<Point> route,double speed,Map<String,String> events,
                       String permission,String held,boolean global,boolean persistent,double chance,String particle,String sound) {
    static String image(Fields f,String key) {
        if (!f.has(key)) return null;
        String file=f.string(key);
        if (!file.matches("[a-z0-9_-]{1,48}[.]png")) throw f.bad("仅支持小写 PNG 文件名");
        return file;
    }
    private static double decimal(Fields f,String key,double fallback,double min,double max) {
        double n=f.has(key)?f.number(key):fallback;
        if (n<min || n>max) throw f.bad(key+" 超出范围 "+min+"～"+max);
        return n;
    }
    public boolean dynamic() {
        return !look.equals("off") || !events.isEmpty() || !route.isEmpty() || poses.size()>1 ||
                poses.contains("wave") || particle!=null || sound!=null;
    }
    static NpcStyle parse(Fields f,String type,World world,Point origin,Program program) {
        var equipment=new TreeMap<String,String>();
        if (f.has("equipment")) {
            var items=new Fields(f.take("equipment"),"equipment");
            for (String slot:List.of("main-hand","off-hand","helmet","chestplate","leggings","boots"))
                if (items.has(slot)) equipment.put(slot,items.string(slot));
            items.done();
            if (!Set.of("mannequin","armor_stand").contains(type)) throw f.bad("仅人形 NPC 支持装备");
        }
        String look=f.or("look","off");
        if (!Set.of("off","nearest","viewer").contains(look)) throw f.bad("look 应为 off、nearest 或 viewer");
        String display=switch(type) {
            case "item_display" -> f.string("item");
            case "block_display" -> f.string("block");
            default -> null;
        };
        var events=new TreeMap<String,String>();
        for (String key:List.of("enter","leave","first","gaze","stay","touch")) if(f.has(key)) {
            String group=f.string(key);
            if (!program.groups().containsKey(group)) throw f.bad("未知动作 "+group);
            events.put(key,group);
        }
        var poses=new ArrayList<String>();
        if(f.has("poses")) {
            if(!type.equals("mannequin")) throw f.bad("poses 仅限 mannequin");
            for (Object pose:f.list("poses")) {
                if (!(pose instanceof String) || !Set.of("stand","sneak","sit","sleep","wave").contains(pose)) throw f.bad("未知姿态 "+pose);
                poses.add((String)pose);
            }
        }
        var route=new ArrayList<Point>();
        if(f.has("route")) {
            route.add(origin);
            for(Object point:f.list("route")) {
                Point p=check(world,point(point));
                if (route.size()>=16 || Math.hypot(p.x()-origin.x(),p.z()-origin.z())>32 ||
                        Math.abs(p.y()-origin.y())>16) throw f.bad("巡逻点过多或超出半径");
                route.add(p);
            }
        }
        long interval=f.has("interval")?f.millis("interval"):2000;
        if (interval<250 || interval>3600000) throw f.bad("间隔范围 250ms～1h");
        return new NpcStyle(Map.copyOf(equipment),f.or("glow",null),display,look,
                decimal(f,"range",6,1,24),List.copyOf(poses),interval,List.copyOf(route),
                decimal(f,"speed",1.5,0.1,6),Map.copyOf(events),f.has("permission")?f.node():null,
                f.or("held",null),f.flag("global-cooldown"),f.flag("persistent-first"),decimal(f,"chance",1,0,1),
                f.or("particle",null),f.or("sound",null));
    }
}
