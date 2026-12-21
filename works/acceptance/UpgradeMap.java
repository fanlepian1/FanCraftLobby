import net.kyori.adventure.nbt.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Offline import for old Java Anvil maps. Only the new copy is ever opened for writing. */
public final class UpgradeMap {
    private static final int SECTOR = 4096;
    private static final BinaryTagIO.Reader READER = BinaryTagIO.reader(16L << 20);

    static CompoundBinaryTag upgrade(CompoundBinaryTag chunk) {
        var sections = chunk.getList("sections");
        var updated = sections;
        for (int i = 0; i < sections.size(); i++) {
            var section = sections.getCompound(i);
            var states = section.getCompound("block_states");
            var palette = states.getList("palette");
            var fixed = palette;
            for (int j = 0; j < palette.size(); j++) {
                var block = palette.getCompound(j);
                if ("minecraft:chain".equals(block.getString("Name"))) {
                    fixed = fixed.set(j, block.putString("Name", "minecraft:iron_chain"), null);
                }
            }
            if (fixed != palette) {
                updated = updated.set(i, section.put("block_states", states.put("palette", fixed)), null);
            }
        }
        return updated == sections ? chunk : chunk.put("sections", updated);
    }

    static int convert(Path source, Path target) throws IOException {
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid region " + source);
        int changed = 0;
        try (var in = new RandomAccessFile(source.toFile(), "r");
             var out = new RandomAccessFile(target.toFile(), "rw")) {
            if (in.length() < 2 * SECTOR || in.length() % SECTOR != 0) throw new IOException("Invalid size " + source);
            byte[] header = new byte[2 * SECTOR];
            in.readFully(header);
            out.write(header);
            for (int slot = 0; slot < 1024; slot++) {
                in.seek(slot * 4L);
                int location = in.readInt();
                if (location == 0) continue;
                int from = location >>> 8, sectors = location & 255;
                if (from < 2 || sectors == 0 || (long)(from + sectors) * SECTOR > in.length())
                    throw new IOException("Invalid offsets in " + source);
                in.seek((long)from * SECTOR);
                int length = in.readInt();
                if (length <= 1 || length > sectors * SECTOR - 4) throw new IOException("Invalid chunk length");
                int codec = in.readUnsignedByte();
                var compression = switch (codec) {
                    case 1 -> BinaryTagIO.Compression.GZIP;
                    case 2 -> BinaryTagIO.Compression.ZLIB;
                    case 3 -> BinaryTagIO.Compression.NONE;
                    default -> throw new IOException("Unsupported compression or external chunk " + codec);
                };
                byte[] data = new byte[length - 1];
                in.readFully(data);
                var named = READER.readNamed(new ByteArrayInputStream(data), compression);
                var chunk = upgrade(named.getValue());
                if (chunk != named.getValue()) {
                    var buffer = new ByteArrayOutputStream();
                    BinaryTagIO.writer().writeNamed(Map.entry(named.getKey(), chunk), buffer, compression);
                    data = buffer.toByteArray();
                    changed++;
                }
                int count = (data.length + 5 + SECTOR - 1) / SECTOR;
                long offset = out.length() / SECTOR;
                if (count > 255 || offset > 0xffffff) throw new IOException("Region limit exceeded");
                out.seek(slot * 4L);
                out.writeInt((int)(offset << 8) | count);
                out.seek(offset * SECTOR);
                out.writeInt(data.length + 1);
                out.writeByte(codec);
                out.write(data);
                out.setLength((offset + count) * SECTOR);
            }
        }
        return changed;
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2) throw new IllegalArgumentException("UpgradeMap <source-world> <new-world>");
        Path world = Path.of(args[0]).toRealPath(), region = world.resolve("region");
        Path dest = Path.of(args[1]).toAbsolutePath().normalize();
        if (!Files.isDirectory(region, LinkOption.NOFOLLOW_LINKS) || dest.getFileName() == null ||
                dest.getParent().toRealPath().startsWith(world) || Files.exists(dest, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Use a snapshot with region/ and a new destination outside the source");
        List<Path> files;
        try (var list = Files.list(region)) {
            files = list.filter(p -> p.getFileName().toString().matches("r\\.-?\\d+\\.-?\\d+\\.mca")).sorted().toList();
        }
        if (files.isEmpty()) throw new IOException("No regions found");
        var temp = Files.createTempDirectory(dest.getParent(), ".fcl-import-");
        var target = Files.createDirectory(temp.resolve("region"));
        int changed = 0;
        for (Path file : files) changed += convert(file, target.resolve(file.getFileName()));
        Files.move(temp, dest);
        System.out.println("Converted regions=" + files.size() + " changedChunks=" + changed);
    }
}
