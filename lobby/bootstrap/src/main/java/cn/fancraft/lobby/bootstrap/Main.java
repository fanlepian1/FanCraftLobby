package cn.fancraft.lobby.bootstrap;

import ch.qos.logback.classic.LoggerContext;
import cn.fancraft.lobby.services.Settings;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Set;

public final class Main {
    private Main() {}
    private static boolean logging;

    public static void main(String[] args) {
        System.setErr(new java.io.PrintStream(System.err,true,StandardCharsets.UTF_8));
        System.setOut(new java.io.PrintStream(System.out,true,StandardCharsets.UTF_8));
        int code=0;
        try {
            if (args.length>0 && args[0].startsWith("--world-")) {
                System.setProperty("logback.configurationFile","logback-preflight.xml");
                WorldDeployment.run(Path.of(".").toAbsolutePath().normalize(),args);
                return;
            }
            if (args.length==1 && args[0].equals("--npc-pack")) {
                System.setProperty("logback.configurationFile","logback-preflight.xml");
                Path root=Path.of(".").toAbsolutePath().normalize();
                System.out.println("NPC PACK "+NpcPack.export(root,ConfigFiles.capture(root).validate().content().hub()));
                return;
            }
            if (args.length>0 && (args[0].startsWith("--db-") || args[0].equals("--repair") ||
                    args[0].equals("--plan") || args[0].equals("--leaf-import") || args[0].equals("--doctor"))) {
                System.setProperty("logback.configurationFile","logback-preflight.xml");
                Maintenance.run(Path.of(".").toAbsolutePath().normalize(),args);
                return;
            }
            var options=Set.of(args);
            if (!Set.of("--local","--safe","--check","--init","--migrate").containsAll(options))
                throw new IllegalArgumentException("支持 --local --safe --check --init --migrate");
            Path root=Path.of(".").toAbsolutePath().normalize();
            if (options.contains("--check")) {
                System.setProperty("logback.configurationFile","logback-preflight.xml");
                ConfigFiles.capture(root).validate();
                System.out.println("CONFIG OK");
                return;
            }
            Files.createDirectories(ConfigFiles.path(root,"data"));
            try (var channel=FileChannel.open(ConfigFiles.path(root,"data/instance.lock"),
                    StandardOpenOption.CREATE,StandardOpenOption.WRITE);
                 var lock=channel.tryLock()) {
                if (lock==null) throw new IllegalStateException("运行目录已被占用");
                if (options.contains("--migrate")) {
                    System.setProperty("logback.configurationFile","logback-preflight.xml");
                    System.out.println("MIGRATE OK previous="+ConfigFiles.capture(root).migrate(root));
                    return;
                }
                Settings.initialize(root);
                Gameplay.initialize(root);
                var settings=Settings.read(root);
                if (options.contains("--init")) {
                    Gameplay.read(root);
                    System.out.println("CONFIG OK");
                    return;
                }
                boolean local=options.contains("--local");
                String secret=local?null:System.getenv(settings.boot().secretEnv());
                if (!local && (secret==null || secret.isBlank()))
                    throw new IllegalStateException("缺少 Velocity 密钥环境变量 "+settings.boot().secretEnv());
                logging=true;
                run(new Lobby(root,settings,local,options.contains("--safe")),secret);
            }
        } catch (Exception ex) {
            System.err.println("START/STOP ERROR "+Lobby.publicError(ex));
            if (logging || !(ex instanceof IllegalArgumentException || ex instanceof IllegalStateException))
                ex.printStackTrace(System.err);
            code=1;
        } finally {
            stopLogging();
        }
        if (code!=0) System.exit(code);
    }

    private static void stopLogging() {
        if (logging && LoggerFactory.getILoggerFactory() instanceof LoggerContext context) context.stop();
    }

    private static void run(Lobby lobby,String secret) throws Exception {
        var hook=Thread.ofPlatform().name("fcl-shutdown").unstarted(() -> {
            try { lobby.close(); } finally { stopLogging(); }
        });
        Runtime.getRuntime().addShutdownHook(hook);
        try (lobby) {
            lobby.start(secret);
            var input=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8));
            for (String line;(line=input.readLine())!=null;) {
                if (line.strip().equalsIgnoreCase("stop")) return;
                try { lobby.command(line.strip()); }
                catch (Exception ex) { Lobby.CONTROL.warn("REJECTED {}",Lobby.publicError(ex)); }
            }
            // 无标准输入的服务由操作系统信号触发关闭钩子。
            new java.util.concurrent.CountDownLatch(1).await();
        } finally {
            try { Runtime.getRuntime().removeShutdownHook(hook); }
            catch (IllegalStateException ignored) { /* JVM 已开始关闭 */ }
        }
    }
}
