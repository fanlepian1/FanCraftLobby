package cn.fancraft.lobby.bootstrap;

import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import cn.fancraft.protocol.Control;

/** Explicit offline operations. Never call initialize() as a side effect of an inspection. */
final class Maintenance {
    private Maintenance() {}
    static String doctor(Path root,boolean local) throws Exception {
        var files=ConfigFiles.capture(root);
        var boot=files.validate().settings().boot();
        var warnings=new ArrayList<String>();
        if (!local) {
            var secret=System.getenv(boot.secretEnv());
            if (secret==null || secret.isBlank()) warnings.add("missing-forwarding-secret");
            String url=System.getenv("FCL_CONTROL_URI");
            if (url==null) warnings.add("control-disabled");
            else {
                try { Control.endpoint(url); }
                catch (IllegalArgumentException invalid) { warnings.add("invalid-control-endpoint"); }
                if (!boot.id().equals(System.getenv("FCL_NODE_ID"))) warnings.add("node-id-mismatch");
                if (!System.getenv().getOrDefault("FCL_NODE_TOKEN","").matches("[a-zA-Z0-9_-]{32,128}"))
                    warnings.add("invalid-node-token");
            }
        }
        var dir=ConfigFiles.path(root,"extensions");
        var extensions=Files.isDirectory(dir)?ExtensionPlan.discover(dir,boot.extensions()):List.<ExtensionPlan>of();
        var missing=new TreeSet<>(boot.extensions());
        extensions.forEach(p->missing.remove(p.name()));
        if (!missing.isEmpty()) warnings.add("unresolved-extensions="+missing);
        long free=Files.getFileStore(root).getUsableSpace()>>20;
        if (free<512) warnings.add("low-disk");
        if (!Files.isWritable(root) || !Files.isWritable(root.resolve("data"))) warnings.add("read-only");
        new DatabaseFiles(root,local).ready();
        return "DOCTOR "+(warnings.isEmpty()?"OK":"WARN")+" mode="+(local?"local":"velocity")+
                " port="+boot.port()+" files="+files.files().size()+" freeMiB="+free+" extensions="+
                extensions.stream().map(ExtensionPlan::name).toList()+" warnings="+warnings;
    }
    static void run(Path root,String[] args) throws Exception {
        boolean local=args.length>1 && args[args.length-1].equals("--local");
        int n=args.length-(local?1:0);
        String op=args[0];
        if (n==1 && op.equals("--doctor")) { System.out.println(doctor(root,local));return; }
        if (args.length==1 && op.equals("--plan")) {
            var current=ConfigFiles.capture(root);
            System.out.println("PLAN changes="+current.differences(current.complete()));
            return;
        }
        Files.createDirectories(ConfigFiles.path(root,"data"));
        try (var channel=FileChannel.open(ConfigFiles.path(root,"data/instance.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
             var lock=channel.tryLock()) {
            if (lock==null) throw new IllegalStateException("运行目录已被占用，请停服后再操作");
            // Only open rolling file appenders after acquiring the exclusive instance lock.
            if (Set.of("--repair","--db-backup","--db-restore","--leaf-import").contains(op)) {
                System.setProperty("logback.configurationFile","logback.xml");
                var audit=org.slf4j.LoggerFactory.getLogger("cn.fancraft.audit");
                try {
                    execute(root,args,local,n,op);
                    audit.info("actor=offline op={} local={} result=ok",op,local);
                } catch (Exception failure) {
                    audit.warn("actor=offline op={} local={} result=failed",op,local);
                    throw failure;
                } finally {
                    if (org.slf4j.LoggerFactory.getILoggerFactory() instanceof ch.qos.logback.classic.LoggerContext ctx)
                        ctx.stop();
                }
            } else execute(root,args,local,n,op);
        }
    }
    private static void execute(Path root,String[] args,boolean local,int n,String op) throws Exception {
        if (args.length==1 && op.equals("--repair")) {
            var current=ConfigFiles.capture(root);
            System.out.println("REPAIR OK previous="+current.install(root,current.complete()));
            return;
        }
        if (args.length==2 && op.equals("--leaf-import")) {
            System.out.println("LEAF DRAFT "+LeafImport.run(root,Path.of(args[1])));
            return;
        }
        DatabaseFiles files=new DatabaseFiles(root,local);
        try {
            if (op.equals("--db-restore") && n==2)
                System.out.println("DB RESTORED previous="+files.restore(args[1]));
            else if (op.equals("--db-check") && n==1) System.out.println("DB OK "+files.check());
            else if (op.equals("--db-backup") && n==1) System.out.println("DB BACKUP id="+files.backup());
            else if (op.equals("--db-verify") && n==2) System.out.println("DB VERIFIED "+files.verifyBackup(args[1]));
            else if (op.equals("--db-list") && n==1) System.out.println("DB LIST "+files.list());
            else throw new IllegalArgumentException("请核对维护命令、备份 ID 和末尾的 --local");
        } catch (java.sql.SQLException bad) {
            throw new IllegalStateException("数据库校验或维护失败，检查磁盘及备份，SQLite code="+bad.getErrorCode());
        }
    }
}
