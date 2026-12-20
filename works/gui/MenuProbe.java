package fixture;

import cn.fancraft.lobby.api.FCLExtension;
import net.minestom.server.entity.Player;
import java.util.Set;

public final class MenuProbe implements FCLExtension {
    @Override public void enable(Context context) {
        context.command("opengui",null,(p,s)->context.openMenu(p,"fcl:menu/main"));
    }
    @Override public Set<Integer> menuEntries(Player p,String menu,int count) {
        if (count!=2) throw new AssertionError();
        return Set.of(0,1);
    }
    @Override public int itemFrame(Player p,String item,int count) {
        System.out.println("GUI FRAME "+item);
        return count-1;
    }
    @Override public void menuEvent(Player p,String id,String event,int page) {
        System.out.println("GUI EVENT "+id+" "+event+" "+page);
    }
    @Override public Boolean condition(Player p,String key,Object input) {
        return key.equals("valid")?Boolean.valueOf(input instanceof Long n && n==7):null;
    }
    @Override public boolean action(Player p,String key,Object input) {
        if (!key.equals("save") || !(input instanceof Long n)) return false;
        System.out.println("ACTION save "+n);
        return true;
    }
    @Override public void close() {}
}
