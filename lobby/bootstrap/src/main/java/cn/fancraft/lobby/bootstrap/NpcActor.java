package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.HubPlan;
import cn.fancraft.lobby.engine.NpcStyle;
import cn.fancraft.lobby.engine.Template;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.*;
import net.minestom.server.entity.metadata.avatar.MannequinMeta;
import net.minestom.server.entity.metadata.display.*;
import net.minestom.server.entity.metadata.other.InteractionMeta;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.*;
import net.minestom.server.network.packet.server.play.*;
import net.minestom.server.network.player.ResolvableProfile;
import net.minestom.server.particle.Particle;
import net.minestom.server.sound.SoundEvent;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** One shared model. Only look packets and interaction state differ per viewer. */
final class NpcActor extends Entity {
    final HubPlan.Npc def;
    private final NpcStyle style;
    private final Map<Player,View> views=new IdentityHashMap<>();
    final String firstKey;
    private final Map<Gameplay.User,Map<String,Long>> cooldowns=new IdentityHashMap<>();
    private final Map<String,Long> global=new HashMap<>();
    private final EntityEquipmentPacket equipment;
    private final TeamsPacket color;
    private final String team;
    private long nextFrame;
    private int frame,waypoint=1;
    Entity hitbox;
    long turns,triggers,moves,frames;

    private static final class View {
        boolean inside,touch,gaze,tracking;
        long stay;
        float yaw,pitch;
    }

    static void validate(HubPlan.Npc npc) {
        var s=npc.style();
        if (s.glow()!=null && NamedTextColor.NAMES.value(s.glow())==null)
            throw new IllegalArgumentException("未知 NPC 描边颜色 "+s.glow());
        for (String id:s.equipment().values()) material(id);
        if (npc.type().equals("item_display")) material(s.display());
        if (npc.type().equals("block_display") && Block.fromKey(s.display())==null)
            throw new IllegalArgumentException("未知展示方块");
        if (s.held()!=null) material(s.held());
        if (s.particle()!=null && !(Particle.fromKey(s.particle()) instanceof Particle.Simple))
            throw new IllegalArgumentException("NPC 需要简单粒子");
        if (s.sound()!=null && SoundEvent.fromKey(s.sound())==null)
            throw new IllegalArgumentException("未知 NPC 音效");
    }
    private static Material material(String id) {
        Material m=Material.fromKey(id);
        if (m==null || m==Material.AIR) throw new IllegalArgumentException("无效 NPC 物品 "+id);
        return m;
    }
    private static Key key(String file) {
        return file==null?null:Key.key("fancraft","npc/"+file.substring(0,file.length()-4));
    }

    NpcActor(String id,HubPlan.Npc def) {
        super(Objects.requireNonNull(EntityType.fromKey(def.type())));
        this.def=def;
        firstKey="npc_"+UUID.nameUUIDFromBytes(id.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString().replace("-","");
        style=def.style();
        team="fcln"+getEntityId();
        var empty=Component.empty();
        color=style.glow()==null?null:new TeamsPacket(team,new TeamsPacket.CreateTeamAction(empty,(byte)0,
                TeamsPacket.NameTagVisibility.ALWAYS,TeamsPacket.CollisionRule.NEVER,NamedTextColor.NAMES.value(style.glow()),
                empty,empty,List.of(getUuid().toString())));
        setGlowing(color!=null);
        var slots=new EnumMap<EquipmentSlot,ItemStack>(EquipmentSlot.class);
        style.equipment().forEach((k,v)->slots.put(EquipmentSlot.valueOf(k.toUpperCase(Locale.ROOT).replace('-','_')),ItemStack.of(material(v))));
        equipment=slots.isEmpty()?null:new EntityEquipmentPacket(getEntityId(),Map.copyOf(slots));
        var title=new Template(def.name()).render(key -> null);
        if (getEntityMeta() instanceof MannequinMeta meta) {
            meta.setImmovable(true);
            meta.setDisplayedSkinParts((byte)127);
            var skin=def.skin();
            if (skin!=null) {
                var profile=skin.textures()==null?
                    new ResolvableProfile(new ResolvableProfile.Partial(skin.name(),skin.uuid(),List.of())):
                    new ResolvableProfile(new PlayerSkin(skin.textures(),skin.signature()));
                if (skin.png()!=null || skin.cape()!=null)
                    profile=new ResolvableProfile(profile.profile(),new PlayerSkin.Patch(key(skin.png()),key(skin.cape()),null,
                            skin.png()==null?null:skin.slim()));
                meta.setProfile(profile);
            }
        }
        if (getEntityMeta() instanceof InteractionMeta meta) size(meta,this);
        else if (getEntityMeta() instanceof TextDisplayMeta meta) {
            meta.setText(title);
            meta.setBillboardRenderConstraints(AbstractDisplayMeta.BillboardConstraints.CENTER);
        } else if (getEntityMeta() instanceof ItemDisplayMeta meta) meta.setItemStack(ItemStack.of(material(style.display())));
        else if (getEntityMeta() instanceof BlockDisplayMeta meta) meta.setBlockState(Block.fromKey(style.display()));
        else {
            set(net.minestom.server.component.DataComponents.CUSTOM_NAME,title);
            setCustomNameVisible(true);
        }
        if (!style.poses().isEmpty()) pose(style.poses().getFirst());
    }
    static void size(InteractionMeta meta,Entity entity) {
        meta.setWidth(1);meta.setHeight(2);entity.setBoundingBox(1,2,1);
    }
    @Override public void updateNewViewer(Player player) {
        super.updateNewViewer(player);
        if (color!=null) player.sendPacket(color);
        if (equipment!=null) player.sendPacket(equipment);
    }
    @Override public void updateOldViewer(Player player) {
        if (color!=null) player.sendPacket(new TeamsPacket(team,new TeamsPacket.RemoveTeamAction()));
        super.updateOldViewer(player);
    }
    void forget(Player p,Gameplay.User user) { views.remove(p);cooldowns.remove(user); }
    boolean allowed(Player player,Gameplay.User user) {
        return (style.permission()==null || user.allowed(style.permission())) &&
                (style.held()==null || player.getItemInMainHand().material()==Material.fromKey(style.held()));
    }
    boolean roll(Gameplay.User user,String key,long now) {
        var limits=style.global()?global:cooldowns.computeIfAbsent(user,u->new HashMap<>());
        if (now<limits.getOrDefault(key,Long.MIN_VALUE)) return false;
        limits.put(key,now+def.cooldown()*1_000_000);
        if (ThreadLocalRandom.current().nextDouble()>=style.chance()) return false;
        return true;
    }

    private void pose(String name) {
        setSneaking(name.equals("sneak"));
        setPose(switch(name) {
            case "sneak" -> EntityPose.SNEAKING;
            case "sit" -> EntityPose.SITTING;
            case "sleep" -> EntityPose.SLEEPING;
            default -> EntityPose.STANDING;
        });
    }
    private void animate(boolean effects) {
        frames++;
        if (!style.poses().isEmpty()) {
            String name=style.poses().get(frame);
            frame=(frame+1)%style.poses().size();
            pose(name);
            if (name.equals("wave")) sendPacketToViewers(new EntityAnimationPacket(getEntityId(),EntityAnimationPacket.Animation.SWING_MAIN_ARM));
        }
        var p=getPosition();
        if (effects && style.particle()!=null)
            sendPacketToViewers(new ParticlePacket(Objects.requireNonNull(Particle.fromKey(style.particle())),
                    p.x(),p.y()+1,p.z(),.2f,.2f,.2f,0,3));
        if (style.sound()!=null) {
            Sound sound=Sound.sound(Objects.requireNonNull(SoundEvent.fromKey(style.sound())),Sound.Source.NEUTRAL,1,1);
            for (Player viewer:getViewers()) if (p.distance(viewer.getPosition())<=style.range())
                viewer.playSound(sound,p.x(),p.y(),p.z());
        }
    }
    private Runnable unpin;
    void releasePin() { if (unpin!=null) {unpin.run();unpin=null;} }
    private void patrol(LobbyWorld world) {
        Pos from=getPosition(),to=LobbyWorld.pos(style.route().get(waypoint));
        double d=from.distance(to),step=style.speed()*.1;
        Pos next=d<=step?to:from.lerp(to,step/d).withLookAt(to);
        if (d<=step) waypoint=(waypoint+1)%style.route().size();
        if (!getInstance().isChunkLoaded(next)) {
            getInstance().loadChunk(next.chunkX(),next.chunkZ());
            return;
        }
        if (next.chunkX()!=from.chunkX() || next.chunkZ()!=from.chunkZ()) {
            var pin=world.pinScene(next);
            releasePin();
            unpin=pin;
        }
        refreshPosition(next);
        if (hitbox!=null) hitbox.refreshPosition(next);
        moves++;
    }
    private void fire(Gameplay.User user,String key,long now) {
        String group=style.events().get(key);
        if (group!=null && roll(user,key,now)) {
            user.start(group,false,"npc",null);
            triggers++;
        }
    }
    private void turn(Player viewer,View v,Pos angle,boolean reset) {
        if (!reset && v.tracking && Math.abs(v.yaw-angle.yaw())<1 && Math.abs(v.pitch-angle.pitch())<1 && style.route().isEmpty()) return;
        v.tracking=!reset;
        v.yaw=angle.yaw();v.pitch=angle.pitch();
        viewer.sendPacket(new EntityRotationPacket(getEntityId(),v.yaw,v.pitch,true));
        viewer.sendPacket(new EntityHeadLookPacket(getEntityId(),v.yaw));
        turns++;
    }
    private void exit(Gameplay host,Player p,View v,long now) {
        if (v.inside) {
            var user=host.current(p);
            if (user!=null && allowed(p,user)) fire(user,"leave",now);
        }
        if (v.tracking && getViewers().contains(p)) turn(p,v,getPosition(),true);
    }
    void pulse(Gameplay host,LobbyWorld world,long now) {
        if (!style.dynamic()) return;
        if (!getViewers().isEmpty()) {
            if (!style.route().isEmpty()) patrol(world);
            if (now>=nextFrame) {
                animate(host.pressure.level()<2);
                nextFrame=now+style.interval()*1_000_000;
            }
        }
        double limit=style.range()*style.range();
        Pos origin=getPosition().add(0,getEyeHeight(),0);
        for (var it=views.entrySet().iterator();it.hasNext();) {
            var entry=it.next();
            var p=entry.getKey();
            if (!getViewers().contains(p) || p.getPosition().distanceSquared(getPosition())>limit) {
                exit(host,p,entry.getValue(),now);
                it.remove();
            }
        }
        Pos closest=null;
        double best=limit;
        for (Player p:getViewers()) {
            var pos=p.getPosition();
            double distance=pos.distanceSquared(getPosition());
            if (distance>limit) continue;
            var user=host.current(p);
            if (user==null) continue;
            if (style.look().equals("nearest") && distance<=best) {
                closest=pos.add(0,p.getEyeHeight(),0);
                best=distance;
            }
            if (!style.look().equals("viewer") && style.events().isEmpty()) continue;
            var v=views.computeIfAbsent(p,ignored->new View());
            if (style.look().equals("viewer")) turn(p,v,origin.withLookAt(pos.add(0,p.getEyeHeight(),0)),false);
            if (style.events().isEmpty()) continue;
            if (!allowed(p,user)) {v.inside=v.touch=v.gaze=false;continue;}
            if (!v.inside) {
                v.inside=true;
                if (style.events().containsKey("first") && user.firstNpc(firstKey,style.persistent())) fire(user,"first",now);
                fire(user,"enter",now);
                v.stay=now+style.interval()*1_000_000;
            }
            if (now>=v.stay) {fire(user,"stay",now);v.stay=now+style.interval()*1_000_000;}
            boolean touch=distance<.85*.85;
            if (touch && !v.touch) fire(user,"touch",now);
            v.touch=touch;
            if (style.events().containsKey("gaze")) {
                var eye=pos.add(0,p.getEyeHeight(),0);
                boolean gaze=eye.distance(origin)>.01 && eye.direction().dot(eye.withLookAt(origin).direction())>.99 &&
                        p.hasLineOfSight(hitbox==null?this:hitbox);
                if (gaze && !v.gaze) fire(user,"gaze",now);
                v.gaze=gaze;
            }
        }
        if (style.look().equals("nearest")) {
            Pos a=closest==null?(style.route().isEmpty()?LobbyWorld.pos(def.pos()):getPosition()):origin.withLookAt(closest);
            if (Math.abs(a.yaw()-origin.yaw())>=1 || Math.abs(a.pitch()-origin.pitch())>=1) {
                setView(a.yaw(),a.pitch());turns++;
            }
        }
    }
}
