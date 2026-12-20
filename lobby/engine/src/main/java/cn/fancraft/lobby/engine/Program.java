package cn.fancraft.lobby.engine;

import net.kyori.adventure.text.Component;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;

/** 完整编译后的只读资源；所有引用在发布前解析。 */
public record Program(Map<String,Group> groups,Map<String,Item> items,ZoneId zone,Set<String> menuTargets,Set<String> noticeTargets,Set<String> warpTargets,Map<String,Object> conditions,Map<String,Value> derived) {
    void requireFormula(String id) {
        if (!derived.containsKey(id)) throw new IllegalArgumentException("未知派生变量 "+id);
    }
    public Program {
        conditions=Map.copyOf(conditions);
        derived=Map.copyOf(derived);
        groups=Map.copyOf(groups);
        items=Map.copyOf(items);
        menuTargets=Set.copyOf(menuTargets);
        noticeTargets=Set.copyOf(noticeTargets);
        warpTargets=Set.copyOf(warpTargets);
    }
    @FunctionalInterface public interface Value { Object get(Engine.Run run); }
    public record Group(String permission,Rule guard,List<Step> steps) {
        public Group { steps=List.copyOf(steps); }
    }
    @FunctionalInterface public interface Step { void run(Engine.Run run); }
    @FunctionalInterface public interface Rule {
        /** null 表示未知，不可当作 false 放行。 */
        Boolean test(Engine.Run run);
    }
    public record RenderedItem(String id,String material,int count,Component name,List<Component> lore,
                               boolean glow,String model,Integer modelData,ItemStyle style) {}
    public record Item(String id,String material,int maximum,String amount,Template name,List<Template> lore,
                       boolean glow,String model,Integer modelData,String use,String left,String shiftLeft,String shiftRight,ItemStyle style) {
        public Item { lore=List.copyOf(lore); }
        public String action(boolean right,boolean shift) {
            if (right) return shift && shiftRight!=null?shiftRight:use;
            return shift && shiftLeft!=null?shiftLeft:left;
        }
        public RenderedItem render(Function<String,Object> input) {
            String n=amount.startsWith("%")?Objects.toString(input.apply(amount.substring(1,amount.length()-1)),"?"):amount;
            int count;
            try { count=Integer.parseInt(n); } catch (NumberFormatException ex) { count=0; }
            var lines=new ArrayList<Component>();
            for (var line:lore) lines.add(line.render(input));
            if (count<1 || count>maximum) {
                count=1;
                lines.add(Component.text("数量 "+n.substring(0,Math.min(n.length(),48))));
            }
            return new RenderedItem(id,material,count,name==null?null:name.render(input),List.copyOf(lines),glow,model,modelData,style);
        }
    }
}
