package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.FeaturePlan;
import cn.fancraft.lobby.engine.HubPlan;
import cn.fancraft.lobby.services.Settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** A bounded snapshot of managed UTF-8 sources. Never include logs, secrets, databases or JARs. */
record ConfigFiles(Map<String,String> files) {
    private static final String SECURITY="configs/security.yml";
    private static final String SHARED="modules/shared/";
    private static final Pattern VERSION=Pattern.compile("(?m)^(config-version:[ \\t]*)1([ \\t]*(?:#.*)?)$");
    private static final Set<String> FIXED;
    static {
        var names=new TreeSet<>(Settings.files());
        Stream.concat(HubPlan.FILES.stream(),FeaturePlan.FILES.stream()).forEach(s->names.add("modules/"+s+"/config.yml"));
        FIXED=Set.copyOf(names);
    }
    ConfigFiles { files=Map.copyOf(files); }
    static Path path(Path root,String name) throws IOException {
        Path file=root.resolve(name).normalize();
        if (!file.startsWith(root)) throw new IOException("配置路径越界");
        for (var p=file;!p.equals(root);p=p.getParent())
            if (Files.isSymbolicLink(p) || Files.exists(p,LinkOption.NOFOLLOW_LINKS) &&
                    Files.readAttributes(p,java.nio.file.attribute.BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS).isOther())
                throw new IOException("配置不允许链接或特殊文件");
        return file;
    }
    static ConfigFiles capture(Path root) throws IOException {
        root=root.toAbsolutePath().normalize();
        var names=new TreeSet<>(FIXED);
        var folder=path(root,SHARED);
        if (Files.isDirectory(folder)) try (var walk=Files.walk(folder,5)) {
            int visited=0;
            for (var it=walk.iterator();it.hasNext();) {
                var p=it.next();
                if (++visited>1024) throw new IOException("共享目录条目超限");
                if (Files.isSymbolicLink(p)) throw new IOException("共享配置不允许链接");
                if (Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS) && p.getFileName().toString().matches("[a-zA-Z0-9_-]+[.]ya?ml")) {
                    String name=root.relativize(p).toString().replace('\\','/');
                    names.add(name);
                    if (names.size()>FIXED.size()+64) throw new IOException("共享配置超过 64 份");
                }
            }
        }
        Map<String,String> data=new TreeMap<>();
        for (String name:names) {
            var file=path(root,name);
            if (Files.notExists(file)) continue;
            try (var input=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes=input.readNBytes(131073);
                if (bytes.length>131072) throw new IOException(name+" 超过 128 KiB");
                String text=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
                data.put(name,text);
            }
        }
        return new ConfigFiles(data);
    }
    private static String group(String file) {
        if (file.startsWith(SHARED)) return "shared";
        if (file.startsWith("modules/")) return file.split("/")[1];
        return file.substring(file.lastIndexOf('/')+1,file.length()-4);
    }
    Set<String> changes(ConfigFiles next) {
        var keys=new TreeSet<>(files.keySet());
        keys.addAll(next.files.keySet());
        var changed=new TreeSet<String>();
        for (String key:keys) if (!Objects.equals(files.get(key),next.files.get(key))) changed.add(group(key));
        return Collections.unmodifiableSet(changed);
    }
    ConfigFiles select(ConfigFiles incoming,String scope) {
        if (scope.equals("all")) return incoming;
        if (!scope.equals("shared") && FIXED.stream().noneMatch(n->group(n).equals(scope)))
            throw new IllegalArgumentException("未知配置范围");
        var result=new TreeMap<>(files);
        result.keySet().removeIf(k->group(k).equals(scope));
        incoming.files.forEach((k,v)->{ if (group(k).equals(scope)) result.put(k,v); });
        return new ConfigFiles(result);
    }
    record Parsed(Settings settings,Gameplay.Content content) {}
    Parsed validate() throws IOException { return new Parsed(Settings.read(files),Gameplay.read(files)); }

    ConfigFiles upgrade() {
        Settings.read(files);
        String old=files.get(SECURITY);
        var matcher=VERSION.matcher(old);
        if (!matcher.find()) {
            if (Pattern.compile("(?m)^config-version:[ \\t]*2[ \\t]*(?:#.*)?$").matcher(old).find()) return this;
            throw new IllegalArgumentException("security.yml 版本行格式不支持自动迁移");
        }
        String newline=old.contains("\r\n")?"\r\n":"\n";
        String updated=old.substring(0,matcher.end(1))+"2"+old.substring(matcher.end(1)+1)+newline+
                "# 玩家命令全局冷却，毫秒，热重载。"+newline+"command-cooldown-ms: 150"+newline+
                "# 可信第三方扩展名，重启生效。"+newline+"trusted-extensions: []"+newline;
        var copy=new TreeMap<>(files);
        copy.put(SECURITY,updated);
        return new ConfigFiles(copy);
    }
    private static Path backupPath(Path root,String id) throws IOException {
        if (!id.matches("[a-f0-9]{32}")) throw new IllegalArgumentException("无效备份 ID");
        return path(root,"data/backups/config/"+id);
    }
    String backup(Path root) throws IOException {
        String id=UUID.randomUUID().toString().replace("-","");
        Path folder=backupPath(root,id);
        Files.createDirectories(folder);
        if (Files.getFileStore(folder).supportsFileAttributeView("posix"))
            Files.setPosixFilePermissions(folder,java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        for (var e:files.entrySet()) {
            Path dest=path(folder,e.getKey());
            Files.createDirectories(dest.getParent());
            Files.writeString(dest,e.getValue(),StandardOpenOption.CREATE_NEW);
        }
        Files.writeString(folder.resolve(".complete"),"1",StandardOpenOption.CREATE_NEW);
        return id;
    }
    String restore(Path root,String id,String scope) throws IOException {
        Path folder=backupPath(root,id);
        if (!Files.isRegularFile(path(folder,".complete"))) throw new IOException("找不到完整备份");
        return install(root,select(capture(folder),scope));
    }
    String migrate(Path root) throws IOException { return install(root,upgrade()); }

    String install(Path root,ConfigFiles next) throws IOException {
        next.validate();
        if (equals(next)) return "unchanged";
        if (!next.files.keySet().containsAll(files.keySet()))
            throw new IOException("恢复将删除现有配置，请先移出冲突文件");
        var changed=next.files.keySet().stream().filter(k->!Objects.equals(files.get(k),next.files.get(k))).sorted().toList();
        String id=backup(root);
        if (!equals(capture(root))) throw new IOException("配置已变化，请重新预检");
        var written=new ArrayDeque<String>();
        try {
            for (String name:changed) {
                write(root,name,next.files.get(name));
                written.push(name);
            }
            if (!capture(root).equals(next)) throw new IOException("写入后校验失败");
        } catch (IOException failure) {
            var error=new IOException("写入失败，已尝试回退，备份 "+id,failure);
            for (String name:written) try {
                if (files.containsKey(name)) write(root,name,files.get(name));
                else Files.deleteIfExists(path(root,name));
            } catch (IOException revert) { error.addSuppressed(revert); }
            throw error;
        }
        return id;
    }
    private static void write(Path root,String name,String value) throws IOException {
        Path file=path(root,name);
        Files.createDirectories(file.getParent());
        Path temp=Files.createTempFile(file.getParent(),".fcl-",".tmp");
        try {
            Files.writeString(temp,value);
            Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }
}
