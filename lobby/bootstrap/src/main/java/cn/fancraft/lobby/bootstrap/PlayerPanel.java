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
import net.minestom.server.item.Material;
import net.minestom.server.network.packet.server.play.SetCooldownPacket;

/** 每人独立的只读容器。窗口编号会循环，另发版本号，拒绝旧页面和旧布局的点击。 */
final class PlayerPanel {
    static final Tag<String> ID=Tag.String("fcl:item_id");
    private static final class Window extends Inventory {
        int revision;
        boolean bindingsChanged;
        final String id;
        final HubPlan.Menu menu;
        Window(String id,HubPlan.Menu menu,Component title,int revision) {
            super(switch (menu.type()) {
                case "anvil" -> InventoryType.ANVIL;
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
    private final Gameplay.User user;
    private final Extensions extensions;
    private Map<Integer,HubPlan.Icon> activeBar=Map.of();
    private final Map<Integer,Long> barDue=new HashMap<>();
    private final ArrayDeque<String> history=new ArrayDeque<>();
    private final Map<String,Integer> remembered=new HashMap<>();
    private final Map<String,Long> cooldowns=new HashMap<>();
    private final Map<Integer,String> equipped=new HashMap<>();
    private final Map<Integer,HubPlan.Icon> visible=new HashMap<>();
    private final Map<Integer,Long> due=new HashMap<>();
    private final long epoch=System.nanoTime();
    private HubPlan hub;
    private Window window;
    private InputForm input;
    private long expires,opened,nextRefresh=Long.MAX_VALUE,barRefresh=Long.MAX_VALUE;
    private int revision,page,lastPage;
    private boolean hook,unversionedClicks;
    private String query="";

    PlayerPanel(Player player,Engine engine,HubPlan hub,Gameplay.User user,Extensions extensions) {
        this.player=player;
        this.engine=engine;
        this.hub=hub;
        this.user=user;
        this.extensions=extensions;
        equip(true);
        player.setHeldItemSlot((byte)hub.selected());
    }
    void replace(HubPlan next,boolean invalidate) {
        if (invalidate || input!=null || window!=null && !window.menu.equals(next.menus().get(window.id))) dispose();
        history.removeIf(id->!next.menus().containsKey(id));
        remembered.keySet().retainAll(next.menus().keySet());
        cooldowns.clear();
        hub=next;
        equip(true);
    }
    private boolean matches(HubPlan.Guard guard) {
        return guard==null || engine.matches(guard.rule());
    }
    private boolean permitted(HubPlan.Menu menu) {
        return menu!=null && (menu.permission()==null || user.allowed(menu.permission())) && matches(menu.guard());
    }
    private HubPlan.Icon state(HubPlan.Icon icon) {
        if (icon==null || !matches(icon.guard())) return null;
        for (var child:icon.states()) if (matches(child.guard())) return child;
        return icon;
    }
    private String frame(HubPlan.Icon icon,long elapsed) {
        if (icon.provider()!=null)
            return icon.frames().get(extensions.itemFrame(icon.provider(),player,icon.item(),icon.frames().size()));
        return icon.frames().size()==1?icon.item():icon.frames().get((int)(elapsed/1_000_000L/icon.interval()%icon.frames().size()));
    }
    private boolean ready(String key,long millis) {
        if (millis==0) return true;
        long now=System.nanoTime();
        if (cooldowns.getOrDefault(key,Long.MIN_VALUE)>now) return false;
        if (cooldowns.size()>=512) {
            cooldowns.values().removeIf(end->end<=now);
            if (cooldowns.size()>=512) return false;
        }
        cooldowns.put(key,now+millis*1_000_000L);
        return true;
    }
    boolean ready(Program.Item item) {
        long millis=item.style().cooldown();
        if (!ready(item.id(),millis)) return false;
        if (millis>0) player.sendPacket(new SetCooldownPacket(Material.fromKey(item.material()).key().asString(),(int)((millis+49)/50)));
        return true;
    }
    Object read(String key) {
        return switch (key) {
            case "menu_page" -> page+1;
            case "menu_pages" -> lastPage+1;
            default -> query;
        };
    }
    private Map<Integer,HubPlan.Icon> profile() {
        for (var bar:hub.profiles()) if (matches(bar.condition())) return bar.slots();
        return hub.hotbar();
    }
    boolean managed(int slot) { return equipped.containsKey(slot) || profile().containsKey(slot); }
    String bound(int slot) {
        var icon=state(profile().get(slot));
        String id=equipped.get(slot);
        return id!=null && icon!=null && icon.frames().contains(id)?id:null;
    }
    void equip(boolean redraw) {
        var inventory=player.getInventory();
        var slots=new HashSet<>(equipped.keySet());
        var next=profile();
        if (activeBar!=next) {
            activeBar=next;
            redraw=true;
            barDue.clear();
        }
        slots.addAll(activeBar.keySet());
        long now=System.nanoTime();
        barRefresh=Long.MAX_VALUE;
        for (int slot:slots) {
            var base=activeBar.get(slot);
            var icon=state(base);
            long interval=period(base,icon);
            boolean expired=now>=barDue.getOrDefault(slot,Long.MIN_VALUE);
            if (interval>0) {
                if (expired || redraw) barDue.put(slot,now+interval*1_000_000L);
                barRefresh=Math.min(barRefresh,barDue.get(slot));
            } else barDue.remove(slot);
            if (bookActive() && slot==input.slot) continue;
            var current=inventory.getItemStack(slot);
            String previous=equipped.get(slot);
            String id=icon==null?null:frame(icon,now-epoch);
            if (!current.isAir() && current.getTag(ID)==null) continue;
            if (id==null) {
                if (previous!=null && previous.equals(current.getTag(ID))) inventory.setItemStack(slot,ItemStack.AIR);
                equipped.remove(slot);
            } else {
                equipped.put(slot,id);
                if (!redraw && (!expired || interval==0) && id.equals(current.getTag(ID))) continue;
                ItemStack desired=Gameplay.stack(engine.item(id));
                if (!desired.equals(current)) inventory.setItemStack(slot,desired);
            }
        }
    }
    private static long period(HubPlan.Icon base,HubPlan.Icon selected) {
        if (selected!=null && selected.interval()>0) return selected.interval();
        return base==null?0:base.interval();
    }
    private String binding(HubPlan.Binding binding,String key) {
        return binding!=null && matches(binding.guard()) && ready(key,binding.cooldown())?binding.action():null;
    }
    private void fire(Window target,String key) {
        if (hook || !user.active()) return;
        var event=target.menu.events().get(key);
        String group=binding(event,target.id+"/"+key);
        hook=true;
        try {
            int currentPage=page+1;
            extensions.each(ext->ext.menuEvent(player,target.id,key,currentPage));
            if (group!=null && (target==window || key.equals("on-close"))) user.start(group,!key.equals("on-close"),key,null);
        }
        finally { hook=false; }
    }
    boolean open(String id,boolean remember) { return open(id,remember,""); }
    private boolean open(String id,boolean remember,String search) {
        var menu=hub.menus().get(id);
        if (!permitted(menu)) return false;
        if (menu.type().equals("dialog") && user.allowed("fcl.menu.legacy"))
            return open(menu.form().fallback(),remember,search);
        var previous=window;
        if (previous!=null && remember && !previous.id.equals(id)) {
            if (history.size()>=16) history.removeLast();
            history.addFirst(previous.id);
        }
        window=null;
        resetInput();
        if (previous!=null && player.getOpenInventory()==previous) player.closeInventory();
        engine.openMenu();
        opened=System.nanoTime();
        expires=opened+menu.timeout()*1_000_000_000L;
        query=search;
        lastPage=0;
        page=query.isEmpty()?remembered.getOrDefault(id,0):0;
        visible.clear();
        due.clear();
        nextRefresh=Long.MAX_VALUE;
        var title=engine.render(menu.title());
        if (menu.form()!=null) {
            input=new InputForm(player,menu,title);
            if (!menu.type().equals("anvil")) return true;
        }
        var next=new Window(id,menu,title,nextRevision());
        window=next;
        if (input!=null) input.anvil(next);
        else draw(true,false);
        if (!player.openInventory(next)) { dispose(); return false; }
        fire(next,"on-open");
        return true;
    }
    private int nextRevision() { return revision=revision%32767+1; }
    boolean back() {
        return open(history.isEmpty()?hub.main():history.removeFirst(),false);
    }
    boolean isOpen() { return window!=null || input!=null; }
    boolean bookActive() { return input!=null && input.menu.type().equals("book"); }
    void navigate(String action) {
        if (window==null) return;
        if (action.equals("@submit")) { if (input!=null) submit(input.text); return; }
        if (action.equals("@root")) { history.clear(); open(hub.main(),false); return; }
        if (window.menu.pages()==null) return;
        int old=page;
        switch (action) {
            case "@clear" -> { query=""; page=0; }
            case "@next" -> page++;
            case "@prev" -> page--;
            default -> page=Integer.parseInt(action.substring(6))-1;
        }
        page=Math.clamp(page,0,lastPage);
        if (page==old && !action.equals("@clear")) return;
        draw(true,true);
        if (window!=null) fire(window,"on-page");
    }
    private List<HubPlan.Icon> entries(HubPlan.Pages pages) {
        var result=new ArrayList<HubPlan.Icon>();
        var selected=pages.provider()==null?null:
                extensions.entries(pages.provider(),player,window.id,pages.entries().size());
        for (int index=0;index<pages.entries().size();index++) {
            if (selected!=null && !selected.contains(index)) continue;
            var entry=pages.entries().get(index);
            if (!query.isEmpty() && !entry.keywords().toLowerCase(Locale.ROOT).contains(query)) continue;
            if (matches(entry.guard())) result.add(entry);
        }
        if (result.isEmpty() && pages.empty()!=null) result.add(pages.empty());
        return result;
    }
    private void draw(boolean full,boolean force) {
        long now=System.nanoTime();
        var menu=window.menu;
        var pages=menu.pages();
        var entries=pages==null?List.<HubPlan.Icon>of():entries(pages);
        if (pages!=null) {
            int limit=Math.max(0,(entries.size()-1)/pages.slots().size());
            if (lastPage!=limit) full=true;
            lastPage=limit;
            if (page>lastPage) { page=lastPage; full=true; force=true; }
            if (pages.remember() && query.isEmpty()) remembered.put(window.id,page);
        }
        boolean changed=force,bindingsChanged=force;
        // 同一轮绘制内复用重复图标，避免填充 54 格时重复解析占位符。
        Map<String,ItemStack> rendered=null;
        nextRefresh=Long.MAX_VALUE;
        for (int i=0;i<menu.size();i++) {
            var base=menu.slots().get(i);
            int index=pages==null?-1:pages.slots().indexOf(i);
            if (index>=0) {
                int pos=page*pages.slots().size()+index;
                base=pos<entries.size()?entries.get(pos):null;
            }
            var icon=state(base);
            var prior=visible.get(i);
            if (prior!=icon) bindingsChanged=true;
            if (!full && icon==prior && due.getOrDefault(i,Long.MAX_VALUE)>now) {
                nextRefresh=Math.min(nextRefresh,due.getOrDefault(i,Long.MAX_VALUE));
                continue;
            }
            if (icon!=null) visible.put(i,icon);
            else visible.remove(i);
            long ms=period(base,icon);
            long when=ms==0?Long.MAX_VALUE:now+ms*1_000_000L;
            due.put(i,when);
            nextRefresh=Math.min(nextRefresh,when);
            ItemStack stack=ItemStack.AIR;
            if (icon!=null) {
                if (rendered==null) rendered=new HashMap<>();
                String item=frame(icon,now-opened);
                stack=rendered.computeIfAbsent(item,id->Gameplay.stack(engine.item(id)));
            }
            if (prior!=icon || !stack.equals(window.getItemStack(i))) {
                window.setItemStack(i,stack,false);
                changed=true;
            }
        }
        if (changed && player.getOpenInventory()==window) {
            window.revision=nextRevision();
            window.bindingsChanged|=bindingsChanged;
            if (unversionedClicks && window.bindingsChanged) renewWindow();
            else window.update(player);
        }
    }
    // Via 会丢弃部分旧版点击的 stateId。布局变动后以新窗口隔开旧点击，
    // 不重复执行打开/关闭动作，也不因在线人数或动画帧更新而重开。
    private void renewWindow() {
        var old=window;
        var next=new Window(old.id,old.menu,old.getTitle(),nextRevision());
        if (next.getWindowId()==old.getWindowId()) next=new Window(old.id,old.menu,old.getTitle(),nextRevision());
        next.copyContents(old.getItemStacks());
        window=next;
        if (!player.openInventory(next)) dispose();
    }
    void refresh() { if (window!=null && input==null) draw(true,false); }
    void pulse() {
        long now=System.nanoTime();
        if (now>=barRefresh) equip(false);
        if (window!=null && input==null && now>=nextRefresh) draw(false,false);
    }
    void tick() {
        if (isOpen() && (System.nanoTime()>=expires || window!=null && player.getOpenInventory()!=window ||
                !permitted(input==null?window.menu:input.menu))) dispose();
        if (window!=null && input==null) {
            draw(false,false);
            if (window!=null) fire(window,"on-tick");
        }
        equip(false);
    }
    private void resetInput() {
        if (input!=null) {
            input.restore(player);
            input=null;
        }
    }
    void released(AbstractInventory inventory) {
        if (window!=null && window==inventory) finish(true,false);
    }
    private void finish(boolean notify) { finish(notify,true); }
    private void finish(boolean notify,boolean send) {
        var previous=window;
        window=null;
        resetInput();
        visible.clear();
        due.clear();
        history.clear();
        engine.closeMenu();
        if (send && previous!=null && player.isOnline() && player.getOpenInventory()==previous) player.closeInventory();
        if (notify && previous!=null) fire(previous,"on-close");
    }
    void dispose() { finish(false); }
    void close() { if (isOpen()) finish(true); }
    void input(Object packet) {
        if (input==null || System.nanoTime()>=expires || !permitted(input.menu)) return;
        String answer=input.accept(packet);
        if (answer!=null) submit(answer);
    }
    private void submit(String answer) {
        var form=input.menu.form();
        boolean valid=input.valid(answer);
        dispose();
        if (!valid) {
            player.sendMessage(Component.text("输入为空、过长或格式不正确"));
            return;
        }
        if (form.search()!=null) open(form.search(),false,answer.strip().toLowerCase(Locale.ROOT));
        else user.start(form.submit(),false,"form",answer.strip());
    }
    static String action(Map<String,String> actions,boolean right,boolean shift) {
        String side=right?"right":"left";
        return actions.getOrDefault(shift?"shift-"+side:side,actions.getOrDefault(side,actions.get("click")));
    }
    static String key(ClientClickWindowPacket.ClickType type,int button) {
        return switch (type) {
            case PICKUP, QUICK_MOVE -> button<0 || button>1?null:
                    (type==ClientClickWindowPacket.ClickType.QUICK_MOVE?"shift-":"")+(button==0?"left":"right");
            case SWAP -> button==40?"offhand":button>=0 && button<=8?"number-"+(button+1):null;
            case CLONE -> button==2?"middle":null;
            case THROW -> button==0?"drop":button==1?"control-drop":null;
            case PICKUP_ALL -> button==0?"double":null;
            default -> null;
        };
    }
    static boolean strippedClick(ClientClickWindowPacket click,boolean proxied) {
        // ViaVersion ignore-1_20_5-1_21_4-click-items。只读面板从不接受客户端物品。
        return proxied && click.stateId()==-1 && click.changedSlots().isEmpty()
                && ItemStack.Hash.AIR.equals(click.clickedItem());
    }
    String select(ClientClickWindowPacket click,boolean proxied) {
        if (window==null || window!=player.getOpenInventory() || click.windowId()!=window.getWindowId()
                || System.nanoTime()>=expires || !permitted(window.menu)) return null;
        if (click.stateId()!=window.revision) {
            if (!strippedClick(click,proxied)) return null;
            unversionedClicks=true;
            if (window.bindingsChanged) { renewWindow(); return null; }
        }
        String key=key(click.clickType(),click.button());
        if (key==null) return null;
        int slot=click.slot();
        if (input!=null) return slot==2 && key.equals("left")?"@submit":null;
        if (slot==-999 && (key.equals("left") || key.equals("right")))
            return binding(window.menu.events().get("outside"),window.id+"/outside");
        var icon=visible.get(slot);
        if (icon==null) return null;
        var current=window;
        int before=current.revision;
        draw(false,false);
        if (window!=current || current.revision!=before || visible.get(slot)!=icon) return null;
        var actions=icon.actions();
        if (!actions.containsKey(key) && key.startsWith("shift-")) key=key.substring(6);
        if (!actions.containsKey(key) && (key.equals("left") || key.equals("right"))) key="click";
        return binding(actions.get(key),window.id+"/"+page+"/"+slot+"/"+key);
    }
    void resync() {
        if (window!=null && window==player.getOpenInventory()) window.update(player);
        player.getInventory().update(player);
        if (bookActive()) input.sendBook(player);
    }
}
