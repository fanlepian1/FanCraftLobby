package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.HubPlan;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.*;
import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.*;
import net.minestom.server.entity.metadata.display.*;
import net.minestom.server.entity.metadata.other.*;
import net.minestom.server.instance.Chunk;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.*;
import net.minestom.server.network.packet.server.play.EntityEquipmentPacket;
import net.minestom.server.utils.Direction;
import net.minestom.server.utils.Rotation;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Reads the operator's copy only at startup. Never deserializes an entity, inventory, command or click action. */
final class Decorations {
    private static final Set<String> TYPES=Set.of("armor_stand","item_frame","glow_item_frame","painting",
            "item_display","block_display","text_display");
    private record Art(Pos pos,EntityType type,String material,String text,String variant,int flags,int face,int rotation,
                       Map<EquipmentSlot,ItemStack> gear) {}
    private final List<Art> scene=new ArrayList<>();
    private final Map<Art,Entity> live=new IdentityHashMap<>();
    private int skipped;
    Decorations(Path root,HubPlan.World world) throws IOException {
        if (world.decorations()==0 || world.source().equals("generated")) return;
        Path directory=ConfigFiles.path(root,"worlds/"+world.source()+"/entities");
        if (Files.notExists(directory)) return;
        try (var files=Files.list(directory)) {
            for (var file:files.filter(p->p.getFileName().toString().matches("r\\.-?\\d+\\.-?\\d+\\.mca")).sorted().toList()) {
                if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) throw new IOException("无效装饰文件");
                var slots=WorldDeployment.locations(file);
                try (var data=new RandomAccessFile(file.toFile(),"r")) {
                    for (int i=slots.nextSetBit(0);i>=0;i=slots.nextSetBit(i+1)) {
                        data.seek(i*4L);
                        data.seek((data.readInt()>>>8)*4096L);
                        int size=data.readInt()-1;
                        if (size<1 || size>1048576) throw new IOException("无效装饰区块长度");
                        int codec=data.readUnsignedByte();
                        byte[] bytes=new byte[size];
                        data.readFully(bytes);
                        var payload=new ByteArrayInputStream(bytes);
                        try (InputStream raw=switch(codec) {
                            case 1 -> new GZIPInputStream(payload);
                            case 2 -> new InflaterInputStream(payload);
                            case 3 -> payload;
                            default -> throw new IOException("不支持的装饰区块压缩格式 "+codec);
                        }) {
                            var tag=BinaryTagIO.reader(2097152).read(raw);
                            for (var item:tag.getList("Entities")) if (item instanceof CompoundBinaryTag nbt) {
                                var art=read(nbt,world);
                                if (art==null) { skipped++;continue; }
                                if (scene.size()>=world.decorations()) throw new IOException("静态装饰超过 decoration-limit，请精简地图或调整上限");
                                scene.add(art);
                            }
                        }
                    }
                }
            }
        }
    }
    private static String material(CompoundBinaryTag item) {
        String id=item.getString("id");
        return id.matches("(minecraft:)?[a-z0-9_]{1,80}") && Material.fromKey(id)!=null?id:"air";
    }
    private static Art read(CompoundBinaryTag tag,HubPlan.World world) {
        String id=tag.getString("id").replaceFirst("^minecraft:","");
        if (!TYPES.contains(id)) return null;
        var coords=tag.getList("Pos");
        if (coords.size()!=3) return null;
        var rot=tag.getList("Rotation");
        Pos pos=new Pos(coords.getDouble(0),coords.getDouble(1),coords.getDouble(2),
                rot.size()==2?rot.getFloat(0):0,rot.size()==2?rot.getFloat(1):0);
        if (!world.inside(pos.x(),pos.y(),pos.z()) || !Float.isFinite(pos.yaw()+pos.pitch())) return null;
        String mat=material(tag.getCompound(id.equals("item_display")?"item":"Item"));
        if (id.equals("block_display")) {
            mat=tag.getCompound("block_state").getString("Name");
            if (!mat.matches("(minecraft:)?[a-z0-9_]{1,80}") || Block.fromKey(mat)==null) return null;
        }
        var text=tag.getString("text",tag.getCompound("text").getString("text"));
        if (text.length()>512) text=text.substring(0,512);
        String variant=tag.getString("variant","minecraft:kebab");
        if (!variant.matches("(minecraft:)?[a-z0-9_]{1,60}")) variant="minecraft:kebab";
        var gear=new EnumMap<EquipmentSlot,ItemStack>(EquipmentSlot.class);
        var equipment=tag.getCompound("equipment");
        String[] keys={"feet","legs","chest","head","mainhand","offhand"};
        EquipmentSlot[] slots={EquipmentSlot.BOOTS,EquipmentSlot.LEGGINGS,EquipmentSlot.CHESTPLATE,
                EquipmentSlot.HELMET,EquipmentSlot.MAIN_HAND,EquipmentSlot.OFF_HAND};
        for (int i=0;i<keys.length && id.equals("armor_stand");i++) {
            var old=tag.getList(i<4?"ArmorItems":"HandItems");
            var item=equipment.getCompound(keys[i]);
            if (item.size()==0 && old.size()>i%4) item=old.getCompound(i%4);
            String key=material(item);
            if (!key.equals("air")) gear.put(slots[i],ItemStack.of(Objects.requireNonNull(Material.fromKey(key))));
        }
        int flags=(tag.getBoolean("Invisible")?1:0)|(tag.getBoolean("Small")?2:0)|
                (tag.getBoolean("ShowArms")?4:0)|(tag.getBoolean("NoBasePlate")?8:0);
        int face=tag.getByte("Facing",(byte)3);
        if (id.equals("painting")) face=switch(tag.getString("facing","south")) {
            case "north" -> 2;case "east" -> 5;case "west" -> 4;default -> 3;
        };
        return new Art(pos,Objects.requireNonNull(EntityType.fromKey(id)),mat,text,variant,flags,
                Math.clamp(face,0,5),tag.getByte("ItemRotation")&7,Map.copyOf(gear));
    }
    private static Entity create(Art art) {
        Entity entity=new Entity(art.type) {
            @Override public void updateNewViewer(Player viewer) {
                super.updateNewViewer(viewer);
                if (!art.gear.isEmpty()) viewer.sendPacket(new EntityEquipmentPacket(getEntityId(),art.gear));
            }
        };
        entity.setNoGravity(true);
        entity.setInvisible((art.flags&1)!=0);
        entity.setBoundingBox(0,0,0);
        var meta=entity.getEntityMeta();
        if (meta instanceof HangingMeta hanging) hanging.setDirection(Direction.values()[art.face]);
        if (meta instanceof PaintingMeta) {
            var key=MinecraftServer.getPaintingVariantRegistry().getKey(Key.key(art.variant));
            if (key!=null) entity.set(net.minestom.server.component.DataComponents.PAINTING_VARIANT,key);
        } else if (meta instanceof ItemFrameMeta frame) {
            frame.setItem(ItemStack.of(Objects.requireNonNull(Material.fromKey(art.material))));
            frame.setRotation(Rotation.values()[art.rotation]);
        } else if (meta instanceof ArmorStandMeta stand) {
            stand.setMarker(true);
            stand.setSmall((art.flags&2)!=0);
            stand.setHasArms((art.flags&4)!=0);
            stand.setHasNoBasePlate((art.flags&8)!=0);
        } else if (meta instanceof TextDisplayMeta display) display.setText(Component.text(art.text));
        else if (meta instanceof ItemDisplayMeta display) display.setItemStack(ItemStack.of(Objects.requireNonNull(Material.fromKey(art.material))));
        else if (meta instanceof BlockDisplayMeta display) display.setBlockState(Objects.requireNonNull(Block.fromKey(art.material)));
        return entity;
    }
    synchronized void sync(Instance instance) {
        for (var art:scene) if (!live.containsKey(art) && instance.isChunkLoaded(art.pos)) {
            var entity=create(art);
            entity.setInstance(instance,art.pos).join();
            live.put(art,entity);
        }
    }
    synchronized void unload(Chunk chunk) {
        if (live.isEmpty()) return;
        live.entrySet().removeIf(entry->{
            var pos=entry.getKey().pos;
            if (pos.chunkX()!=chunk.getChunkX() || pos.chunkZ()!=chunk.getChunkZ()) return false;
            entry.getValue().remove();
            return true;
        });
    }
    synchronized String summary() {
        return " decorations="+scene.size()+" artLoaded="+live.size()+" artSkipped="+skipped;
    }
}
