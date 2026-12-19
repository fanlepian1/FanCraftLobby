package cn.fancraft.lobby.bootstrap;

import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Minestom RegionFile 会以 rw 打开文件，只允许加载已核对摘要的副本。 */
final class MapSnapshot {
    private MapSnapshot() {}

    static Path prepare(Path root,String source) throws IOException {
        Path worlds=root.resolve("worlds").toRealPath();
        Path region=worlds.resolve(source).resolve("region").toRealPath();
        if (!region.startsWith(worlds) || !region.equals(worlds.resolve(source).resolve("region")))
            throw new IOException("地图目录越界或使用链接");
        List<Path> files;
        try (var stream=Files.list(region)) {
            files=stream.filter(p -> p.getFileName().toString().matches("r\\.-?\\d+\\.-?\\d+\\.mca")).sorted().toList();
        }
        if (files.isEmpty()) throw new IOException("缺少 Anvil 区域文件 "+region);
        var manifest=sha();
        var hashes=new LinkedHashMap<Path,byte[]>();
        for (Path file:files) {
            if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) || Files.size(file)<8192)
                throw new IOException("无效区域文件 "+file);
            byte[] hash=digest(file);
            hashes.put(file,hash);
            manifest.update(file.getFileName().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            manifest.update(hash);
        }
        Path cache=root.resolve("cache/maps").resolve(HexFormat.of().formatHex(manifest.digest()));
        Path target=Files.createDirectories(cache.resolve("region"));
        if (!target.toRealPath().equals(target.toAbsolutePath().normalize())) throw new IOException("地图缓存不能使用链接");
        for (var entry:hashes.entrySet()) {
            Path dest=target.resolve(entry.getKey().getFileName());
            if (!Files.exists(dest)) {
                Path part=Files.createTempFile(target,"region-",".part");
                try {
                    Files.copy(entry.getKey(),part,StandardCopyOption.REPLACE_EXISTING);
                    if (!Arrays.equals(entry.getValue(),digest(part))) throw new IOException("复制期间地图已变化");
                    Files.move(part,dest);
                } finally { Files.deleteIfExists(part); }
            } else if (!Files.isRegularFile(dest,LinkOption.NOFOLLOW_LINKS) ||
                    Files.isSameFile(entry.getKey(),dest) || !Arrays.equals(entry.getValue(),digest(dest))) {
                throw new IOException("地图缓存校验失败 "+dest);
            }
        }
        try (var stream=Files.list(target)) {
            if (stream.anyMatch(p -> p.toString().endsWith(".mca") && !hashes.containsKey(region.resolve(p.getFileName()))))
                throw new IOException("地图缓存包含额外区域");
        }
        return cache;
    }

    private static MessageDigest sha() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    private static byte[] digest(Path p) throws IOException {
        var hash=sha();
        try (var in=new DigestInputStream(Files.newInputStream(p),hash)) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return hash.digest();
    }
}
