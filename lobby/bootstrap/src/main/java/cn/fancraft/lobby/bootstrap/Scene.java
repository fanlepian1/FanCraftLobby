package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.*;
import cn.fancraft.lobby.kernel.ResourceScope;
import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.*;
import net.minestom.server.entity.metadata.other.InteractionMeta;
import net.minestom.server.entity.metadata.display.*;
import java.util.*;
import java.util.function.Function;

/** NPC 无 AI。公共全息文字只在有观察者且文本发生变化时更新。 */
final class Scene {
    private final LobbyWorld world;
    private final Map<Entity,NpcActor> npcs=new HashMap<>();
    Scene(LobbyWorld world) { this.world=world; }

    private final Map<String,Part> parts=new HashMap<>();
    private int created;
    private static final class Part {
        final Object definition;
        final ResourceScope owner=new ResourceScope();
        final List<Runnable> dynamic=new ArrayList<>();
        NpcActor npc;
        Part(Object definition) { this.definition=definition; }
    }
    private Entity place(Part part,EntityType type,Pos pos) {
        return place(part,new Entity(type),pos);
    }
    private Entity place(Part part,Entity entity,Pos pos) {
        part.owner.own("chunk",world.pinScene(pos));
        entity.setHasPhysics(false);
        entity.setNoGravity(true);
        entity.setSilent(true);
        part.owner.own("entity",entity::remove);
        entity.setInstance(world.instance,pos).join();
        created++;
        return entity;
    }

    /** Keep the live index and its pins until every replacement and command has been staged. */
    void replace(HubPlan hub,Function<String,Object> values,Runnable beforePublish) {
        var staged=new LinkedHashMap<String,Part>();
        var added=new ResourceScope();
        try {
            var definitions=new TreeMap<String,Object>();
            definitions.putAll(hub.npcs());
            definitions.putAll(hub.labels());
            definitions.forEach((id,definition)->{
                Part part=parts.get(id);
                if (part==null || !part.definition.equals(definition)) {
                    part=new Part(definition);
                    added.own("part",part.owner::close);
                    if (definition instanceof HubPlan.Npc npc) buildNpc(id,part,npc);
                    else buildLabel(part,(HubPlan.Label)definition,values);
                }
                staged.put(id,part);
            });
            beforePublish.run();
        } catch (RuntimeException failure) {
            try { added.close(); } catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
        var retired=new ArrayList<Part>();
        parts.forEach((key,part)->{ if (part!=staged.get(key)) retired.add(part); });
        parts.clear();
        parts.putAll(staged);
        npcs.clear();
        for (var part:parts.values()) if (part.npc!=null) npcs.put(part.npc.hitbox==null?part.npc:part.npc.hitbox,part.npc);
        retired.forEach(this::release);
    }
    private void release(Part part) {
        try { part.owner.close(); } catch (RuntimeException e) { Lobby.CONTROL.error("场景回收异常",e); }
    }
    void close() {
        npcs.clear();
        parts.values().forEach(this::release);
        parts.clear();
    }
    void tick() { for (var part:parts.values()) part.dynamic.forEach(Runnable::run); }
    void pulse(Gameplay host) {
        long now=System.nanoTime();
        for (var actor:npcs.values()) actor.pulse(host,world,now);
    }
    void forget(Player p,Gameplay.User user) { for (var actor:npcs.values()) actor.forget(p,user); }
    Set<String> firstKeys() {
        var keys=new HashSet<String>();
        for (var actor:npcs.values()) keys.add(actor.firstKey);
        return keys;
    }
    String diagnostics() {
        long turns=0,events=0,moves=0,frames=0;
        for (var a:npcs.values()) { turns+=a.turns;events+=a.triggers;moves+=a.moves;frames+=a.frames; }
        return " sceneParts="+parts.size()+" sceneCreated="+created+" scenePins="+world.pinned()+
                " npcTurns="+turns+" npcEvents="+events+" npcMoves="+moves+" npcFrames="+frames;
    }
    private void buildNpc(String id,Part part,HubPlan.Npc def) {
        var actor=new NpcActor(id,def);
        Pos pos=LobbyWorld.pos(def.pos());
        place(part,actor,pos);
        part.owner.own("patrol",actor::releasePin);
        if (def.type().endsWith("_display")) {
            actor.hitbox=place(part,EntityType.INTERACTION,pos);
            NpcActor.size((InteractionMeta)actor.hitbox.getEntityMeta(),actor.hitbox);
        }
        part.npc=actor;
    }
    private void buildLabel(Part part,HubPlan.Label label,Function<String,Object> values) {
        int index=0;
        for (String line:label.lines()) {
            var entity=place(part,EntityType.TEXT_DISPLAY,LobbyWorld.pos(label.pos()).sub(0,0.29*index++,0));
            var meta=(TextDisplayMeta)entity.getEntityMeta();
            meta.setBillboardRenderConstraints(AbstractDisplayMeta.BillboardConstraints.CENTER);
            var template=new Template(line);
            meta.setText(template.render(values));
            if (!template.dependencies().isEmpty()) part.dynamic.add(() -> {
                if (entity.getViewers().isEmpty()) return;
                Component next=template.render(values);
                if (!next.equals(meta.getText())) meta.setText(next);
            });
        }
    }
    NpcActor target(Player p,Entity target) {
        var npc=npcs.get(target);
        if (npc==null || target.isRemoved() || p.getInstance()!=world.instance || target.getInstance()!=world.instance
                || !target.getViewers().contains(p) || target.getPosition().distance(p.getPosition())>npc.def.distance()
                || !p.hasLineOfSight(target))
            return null;
        return npc;
    }
}
