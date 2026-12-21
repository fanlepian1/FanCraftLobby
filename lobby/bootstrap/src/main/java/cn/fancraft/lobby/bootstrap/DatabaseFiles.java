package cn.fancraft.lobby.bootstrap;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.sql.*;
import java.util.*;

/** Only invoked under the instance lock. Live backups use a separate SQLite snapshot connection. */
final class DatabaseFiles {
    private final Path root;
    private final String name;
    private final Path db,backups,guard;

    DatabaseFiles(Path root,boolean local) throws IOException {
        this.root=root;
        name=local?"local-test":"fancraft";
        db=ConfigFiles.path(root,"data/"+name+".db");
        backups=ConfigFiles.path(root,"data/backups/sqlite/"+name);
        guard=ConfigFiles.path(root,"data/"+name+".restore");
    }
    void ready() throws IOException {
        if (Files.exists(guard)) throw new IOException("检测到中断的数据库恢复，请检查 data/"+name+".restore 与原库归档");
        for (String suffix:List.of("-wal","-shm","-journal")) ConfigFiles.path(root,"data/"+name+".db"+suffix);
    }
    private static void privateDir(Path dir) throws IOException {
        Files.createDirectories(dir);
        if (Files.getFileStore(dir).supportsFileAttributeView("posix"))
            Files.setPosixFilePermissions(dir,java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
    }
    private static String digest(Path file) throws IOException {
        try {
            var hash=MessageDigest.getInstance("SHA-256");
            try (var input=new DigestInputStream(Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS),hash)) {
                input.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(hash.digest());
        } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
    private static Connection open(Path path) throws SQLException,IOException {
        if (!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS) || Files.size(path)==0)
            throw new IOException("找不到有效数据库文件");
        return DriverManager.getConnection("jdbc:sqlite:"+path.toUri().toASCIIString()+"?mode=ro");
    }
    private static String verify(Path file) throws IOException,SQLException {
        try (var connection=open(file);var sql=connection.createStatement()) {
            sql.execute("PRAGMA trusted_schema=OFF");
            try (var r=sql.executeQuery("PRAGMA integrity_check")) {
                if (!r.next() || !"ok".equals(r.getString(1))) throw new SQLException("数据库完整性校验失败");
            }
            try (var r=sql.executeQuery("PRAGMA foreign_key_check")) {
                if (r.next()) throw new SQLException("数据库外键校验失败");
            }
            try (var r=sql.executeQuery("PRAGMA user_version")) {
                if (!r.next() || r.getInt(1)!=1) throw new SQLException("不兼容的数据库版本");
            }
            for (String query:List.of("uuid,name,visits,total_ms,first_join,last_join,last_server FROM players",
                    "uuid,key,type,value FROM player_preferences","uuid,namespace,key,type,value,expires_at,revision FROM player_variables",
                    "uuid,world,x,y,z,yaw,pitch,revision,saved_at FROM player_locations","component,version,applied_at FROM schema_versions"))
                sql.executeQuery("SELECT "+query+" LIMIT 0").close();
            try (var r=sql.executeQuery("SELECT count(*) FROM players")) {
                return "schema=1 players="+r.getLong(1)+" bytes="+Files.size(file);
            }
        }
    }
    String check() throws IOException,SQLException { ready();return verify(db); }
    String backup() throws IOException,SQLException {
        ready();
        String id=UUID.randomUUID().toString().replace("-","");
        Path dir=backups.resolve(id);
        privateDir(dir);
        Path target=dir.resolve("snapshot.db");
        try (var connection=open(db); var sql=connection.prepareStatement("VACUUM INTO ?")) {
            sql.setString(1,target.toString());
            sql.execute();
        }
        verify(target);
        Files.writeString(dir.resolve("sha256"),digest(target),StandardOpenOption.CREATE_NEW);
        return id;
    }
    private Path snapshot(String id) throws IOException {
        if (!id.matches("[a-f0-9]{32}")) throw new IOException("无效数据库备份 ID");
        var path=ConfigFiles.path(root,root.relativize(backups.resolve(id).resolve("snapshot.db")).toString());
        var sum=ConfigFiles.path(root,root.relativize(path.resolveSibling("sha256")).toString());
        if (!Files.isRegularFile(sum) || Files.size(sum)!=64 || !Files.readString(sum).equals(digest(path)))
            throw new IOException("数据库备份缺失或校验失败");
        return path;
    }
    String verifyBackup(String id) throws IOException,SQLException { return verify(snapshot(id)); }
    String list() throws IOException {
        if (!Files.isDirectory(backups)) return "[]";
        try (var dirs=Files.list(backups)) {
            return dirs.filter(p->p.getFileName().toString().matches("[a-f0-9]{32}") && !Files.isSymbolicLink(p)
                    && Files.isRegularFile(p.resolve("sha256"),LinkOption.NOFOLLOW_LINKS))
                    .sorted(Comparator.comparingLong((Path p)->p.toFile().lastModified()).reversed())
                    .limit(20).map(p->p.getFileName().toString()).toList().toString();
        }
    }

    /** Offline only. Preserve the old database including any WAL, even if the old database is corrupt. */
    String restore(String id) throws IOException,SQLException {
        ready();
        Path source=snapshot(id);
        String previous="previous-"+UUID.randomUUID();
        Path dir=backups.resolve(previous);
        privateDir(dir);
        Path temp=dir.resolve("candidate.db");
        Files.copy(source,temp);
        if (!digest(temp).equals(Files.readString(source.resolveSibling("sha256")))) throw new IOException("恢复副本校验失败");
        verify(temp);
        Files.writeString(guard,previous,StandardOpenOption.CREATE_NEW);
        var moved=new ArrayDeque<Path>();
        boolean installed=false;
        try {
            for (String suffix:List.of("","-wal","-shm","-journal")) {
                Path part=db.resolveSibling(db.getFileName()+suffix);
                if (Files.notExists(part)) continue;
                if (!Files.isRegularFile(part,LinkOption.NOFOLLOW_LINKS)) throw new IOException("无效数据库路径");
                Files.move(part,dir.resolve(part.getFileName()),StandardCopyOption.ATOMIC_MOVE);
                moved.push(part);
            }
            Files.move(temp,db,StandardCopyOption.ATOMIC_MOVE);
            installed=true;
            verify(db);
            Files.delete(guard);
            return previous;
        } catch (IOException | SQLException error) {
            if (installed) Files.move(db,temp,StandardCopyOption.ATOMIC_MOVE);
            for (var p:moved) Files.move(dir.resolve(p.getFileName()),p,StandardCopyOption.ATOMIC_MOVE);
            Files.delete(guard);
            throw error;
        }
    }
}
