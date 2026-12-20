package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.*;
import cn.fancraft.lobby.kernel.ResourceScope;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.*;
import net.minestom.server.entity.metadata.other.InteractionMeta;
import java.util.*;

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
        Hologram label;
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
    void replace(HubPlan hub,Runnable beforePublish) {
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
                    else {
                        Part owner=part;
                        part.label=new Hologram((DisplayPlan.Label)definition,(entity,pos)->place(owner,entity,pos));
                    }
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
        // Guard equality uses the YAML source. Shared condition definitions may have changed.
        hub.labels().forEach((id,cfg)->parts.get(id).label.rebind(cfg));
        npcs.clear();
        hits.clear();
        for (var part:parts.values()) if (part.npc!=null) npcs.put(part.npc.hitbox==null?part.npc:part.npc.hitbox,part.npc);
        for (var part:parts.values()) if (part.label!=null && part.label.hitbox!=null) hits.put(part.label.hitbox,part.label);
        retired.forEach(this::release);
    }
    private void release(Part part) {
        try { part.owner.close(); } catch (RuntimeException e) { Lobby.CONTROL.error("场景回收异常",e); }
    }
    void close() {
        npcs.clear();
        hits.clear();
        parts.values().forEach(this::release);
        parts.clear();
    }
    private final Map<Entity,Hologram> hits=new HashMap<>();
    void tick(Gameplay host,long now) {
        for (var part:parts.values()) if (part.label!=null) {
            var anchor=parts.get(part.label.follow());
            part.label.tick(host,now,anchor==null?null:anchor.npc);
        }
    }
    void pulse(Gameplay host) {
        long now=System.nanoTime();
        for (var actor:npcs.values()) actor.pulse(host,world,now);
    }
    void forget(Player p,Gameplay.User user) {
        for (var actor:npcs.values()) actor.forget(p,user);
        for (var part:parts.values()) if (part.label!=null) part.label.forget(p);
    }
    Set<String> firstKeys() {
        var keys=new HashSet<String>();
        for (var actor:npcs.values()) keys.add(actor.firstKey);
        return keys;
    }
    String diagnostics() {
        long turns=0,events=0,moves=0,frames=0;
        for (var a:npcs.values()) { turns+=a.turns;events+=a.triggers;moves+=a.moves;frames+=a.frames; }
        long updates=0,clicks=0,views=0;
        for (var part:parts.values()) if (part.label!=null) {
            updates+=part.label.updates;
            clicks+=part.label.clicks;
            views+=part.label.viewers();
        }
        return " sceneParts="+parts.size()+" sceneCreated="+created+" scenePins="+world.pinned()+
                " npcTurns="+turns+" npcEvents="+events+" npcMoves="+moves+" npcFrames="+frames+
                " holoUpdates="+updates+" holoClicks="+clicks+" holoViews="+views;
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
    Hologram hologram(Entity target) { return hits.get(target); }
    NpcActor target(Player p,Entity target) {
        var npc=npcs.get(target);
        if (npc==null || target.isRemoved() || p.getInstance()!=world.instance || target.getInstance()!=world.instance
                || !target.getViewers().contains(p) || target.getPosition().distance(p.getPosition())>npc.def.distance()
                || !p.hasLineOfSight(target))
            return null;
        return npc;
    }
}
