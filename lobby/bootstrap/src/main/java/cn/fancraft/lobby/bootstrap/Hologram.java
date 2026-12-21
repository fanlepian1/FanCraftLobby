package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.DisplayPlan.*;
import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.*;
import net.minestom.server.entity.*;
import net.minestom.server.entity.metadata.display.*;
import net.minestom.server.entity.metadata.other.InteractionMeta;
import net.minestom.server.item.ItemStack;
import net.minestom.server.network.packet.server.play.EntityMetaDataPacket;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Shared entities have empty metadata. Text and items are sent only to their intended viewer. */
final class Hologram {
    private Label cfg;
    void rebind(Label next) { cfg=next; }
    private final List<Row> rows=new ArrayList<>();
    private final Map<Player,Page> pages=new IdentityHashMap<>();
    private final Map<Line,Component> shared=new IdentityHashMap<>();
    private final Pos origin;
    private Pos anchor;
    final Entity hitbox;
    long updates,clicks;

    private final class Row extends Entity {
        final boolean item;
        final double offset;
        // Minestom may remove a viewer outside the gameplay lock. Re-entry must resend the metadata.
        final Map<Player,Object> sent=new ConcurrentHashMap<>();
        Row(boolean item,int index) {
            super(item?EntityType.ITEM_DISPLAY:EntityType.TEXT_DISPLAY);
            this.item=item;
            offset=-cfg.spacing()*index;
            var meta=(AbstractDisplayMeta)getEntityMeta();
            meta.setScale(new Vec(cfg.scale(),cfg.scale(),cfg.scale()));
            meta.setBillboardRenderConstraints(AbstractDisplayMeta.BillboardConstraints.valueOf(cfg.facing().toUpperCase(Locale.ROOT)));
            if (meta instanceof TextDisplayMeta text) {
                text.setText(Component.empty());
                text.setBackgroundColor(0);
                text.setTextOpacity((byte)cfg.opacity());
                text.setLineWidth(cfg.width());
                text.setShadow(cfg.shadow());
                text.setSeeThrough(cfg.through());
                text.setAlignment(TextDisplayMeta.Alignment.valueOf(cfg.align().toUpperCase(Locale.ROOT)));
            }
        }
        @Override public void updateOldViewer(Player player) {
            sent.remove(player);
            super.updateOldViewer(player);
        }
        void show(Player player,Object value) {
            if (Objects.equals(value,sent.get(player)) || !getViewers().contains(player)) return;
            if (value==null) sent.remove(player);
            else sent.put(player,value);
            if (item) player.sendPacket(new EntityMetaDataPacket(getEntityId(),Map.of(
                    MetadataDef.ItemDisplay.DISPLAYED_ITEM.index(),Metadata.ItemStack(value==null?ItemStack.AIR:(ItemStack)value))));
            else player.sendPacket(new EntityMetaDataPacket(getEntityId(),Map.of(
                    MetadataDef.TextDisplay.TEXT.index(),Metadata.Component(value==null?Component.empty():(Component)value),
                    MetadataDef.TextDisplay.BACKGROUND_COLOR.index(),Metadata.VarInt(value==null?0:cfg.background()))));
            updates++;
        }
    }
    private final class Page {
        int index;
        long rotateAt,clickAt,revision;
        final long[] due=new long[cfg.height()];
        boolean visible;
        void change(int direction,long now) {
            index=Math.floorMod(index+direction,cfg.pages().size());
            rotateAt=now+cfg.rotation();
            Arrays.fill(due,0);
        }
    }
    Hologram(Label cfg,java.util.function.BiConsumer<Entity,Pos> place) {
        this.cfg=cfg;
        origin=anchor=LobbyWorld.pos(cfg.pos());
        for (int i=0;i<cfg.height();i++) {
            boolean item=i<cfg.pages().getFirst().size() && cfg.pages().getFirst().get(i).item()!=null;
            var row=new Row(item,i);
            rows.add(row);
            place.accept(row,anchor.add(0,row.offset,0));
        }
        if (cfg.left()==null && cfg.right()==null) hitbox=null;
        else {
            hitbox=new Entity(EntityType.INTERACTION);
            hitbox.setAutoViewable(false);
            var meta=(InteractionMeta)hitbox.getEntityMeta();
            float width=(float)Math.min(4,2*cfg.scale());
            float height=(float)(cfg.spacing()*(cfg.height()-1)+0.35*cfg.scale());
            meta.setWidth(width);
            meta.setHeight(height);
            hitbox.setBoundingBox(width,height,width);
            place.accept(hitbox,hitPosition());
        }
    }
    private Pos hitPosition() {
        return anchor.add(0,rows.getLast().offset-0.15*cfg.scale(),0);
    }
    private void follow(NpcActor actor) {
        var spawn=LobbyWorld.pos(actor.def.pos());
        var next=origin.add(actor.getPosition().sub(spawn));
        if (next.distanceSquared(anchor)<0.0001) return;
        anchor=next;
        for (var row:rows) row.teleport(anchor.add(0,row.offset,0));
        if (hitbox!=null) hitbox.teleport(hitPosition());
    }
    private boolean allowed(Gameplay.User user) {
        return user.holograms && user.player.getPosition().distanceSquared(anchor)<=cfg.distance()*cfg.distance() && user.passes(cfg.guard());
    }
    void tick(Gameplay host,long now,NpcActor actor) {
        if (actor!=null) follow(actor);
        var viewers=rows.getFirst().getViewers();
        if (!pages.isEmpty()) pages.keySet().removeIf(p->{
            if (viewers.contains(p)) return false;
            hide(p);
            return true;
        });
        if (viewers.isEmpty()) return;
        shared.clear();
        for (var p:viewers) {
            var user=host.current(p);
            if (user==null || !allowed(user)) {
                if (pages.remove(p)!=null) hide(p);
                continue;
            }
            var page=pages.computeIfAbsent(p,k->new Page());
            if (page.rotateAt==0) page.rotateAt=now+cfg.rotation();
            if (cfg.rotation()>0 && now>=page.rotateAt) page.change(1,now);
            if (page.revision!=user.view.revision) {
                page.revision=user.view.revision;
                Arrays.fill(page.due,0);
            }
            var lines=cfg.pages().get(page.index);
            boolean visible=false;
            for (int i=0;i<rows.size();i++) {
                var row=rows.get(i);
                if (i>=lines.size()) { row.show(p,null); continue; }
                var line=lines.get(i);
                if (now>=page.due[i]) {
                    // Keep all rows for one observer in sync without making every observer due at once.
                    long phase=cfg.personal()?user.view.offset(line.frames().interval()):0;
                    long elapsed=Math.max(0,now-phase);
                    page.due[i]=now<phase?phase:line.frames().next(elapsed)+phase;
                    Object content=null;
                    if (user.passes(line.guard())) {
                        if (row.item) content=Gameplay.stack(user.engine.item(line.item()));
                        else if (cfg.personal()) content=user.view.label(line,elapsed,now,page.index+1,cfg.pages().size());
                        else content=shared.computeIfAbsent(line,key->key.frames().at(now).render(host::shared));
                    }
                    row.show(p,content);
                }
                visible|=row.sent.containsKey(p);
            }
            page.visible=visible;
            if (hitbox!=null) {
                boolean near=visible && p.getPosition().distanceSquared(hitbox.getPosition())<=36;
                if (near && !hitbox.getViewers().contains(p)) hitbox.addViewer(p);
                else if (!near && hitbox.getViewers().contains(p)) hitbox.removeViewer(p);
            }
        }
    }
    private void hide(Player p) {
        if (hitbox!=null && hitbox.getViewers().contains(p)) hitbox.removeViewer(p);
        for (var row:rows) row.show(p,null);
    }
    void forget(Player player) {
        pages.remove(player);
        for (var row:rows) row.sent.remove(player);
        if (hitbox!=null && hitbox.getViewers().contains(player)) hitbox.removeViewer(player);
    }
    String select(Gameplay.User user,boolean right,long now) {
        var player=user.player;
        var page=pages.get(player);
        String action=right?cfg.right():cfg.left();
        if (page==null || !page.visible || action==null || now<page.clickAt || !allowed(user) ||
                !hitbox.getViewers().contains(player) || player.getInstance()!=hitbox.getInstance() ||
                player.getPosition().distanceSquared(hitbox.getPosition())>36 || !player.hasLineOfSight(hitbox)) return null;
        return action;
    }
    void activate(Gameplay.User user,String action,long now) {
        var page=pages.get(user.player);
        page.clickAt=now+cfg.cooldown();
        clicks++;
        if (action.startsWith("@")) page.change(action.equals("@next")?1:-1,now);
        else user.start(action,false,"hologram",null);
    }
    String follow() { return cfg.follow(); }
    int viewers() { return pages.size(); }
}
