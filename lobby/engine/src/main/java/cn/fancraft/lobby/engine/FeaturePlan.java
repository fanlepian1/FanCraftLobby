package cn.fancraft.lobby.engine;

import java.io.IOException;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static cn.fancraft.lobby.engine.HubPlan.section;

/** All templates and command targets are validated before publishing a new snapshot. */
public record FeaturePlan(Clock clock,DisplayPlan.Board board,DisplayPlan.Tab tab,Chat chat,MessagePlan messages,Map<String,Route> commands) {
    public static final List<String> FILES=List.of("time","scoreboard","tablist","chat","command","announcement");
    public record Clock(String mode,ZoneId zone,int offset,int period,String weather) {
        public long ticks(Instant now,long elapsedMillis,int base) {
            long value=switch (mode) {
                case "real" -> now.atZone(zone).toLocalTime().toSecondOfDay()*24000L/86400-6000;
                case "cycle" -> base+Math.floorMod(elapsedMillis,period*1000L)*24000/(period*1000L);
                default -> base;
            };
            return Math.floorMod(value+offset,24000);
        }
    }
    public record Chat(String mode,String permission,int length,int delay,int repeat,Template format,Template hover,
                       String click,Program.Rule condition,Template first,Template join,Template quit,MessagePlan.Social social) {}
    public record Route(String name,List<String> aliases,String permission,String action,String argument,
                        int cooldown,int delay,boolean cancelOnMove,boolean hidden,Program.Rule condition) {}
    private static int integer(Fields f,String key,int min,int max) {
        if (f.take(key) instanceof Integer n && n>=min && n<=max) return n;
        throw f.bad(key+" 范围 "+min+"～"+max);
    }
    private static String choice(Fields f,String key,String... values) {
        String s=f.string(key);
        if (!List.of(values).contains(s)) throw f.bad("无效 "+key);
        return s;
    }
    public static FeaturePlan read(Map<String,String> root,Program program) throws IOException {
        return ScopedValue.where(Template.FORMULAS,program::requireFormula).call(()->compile(root,program));
    }
    private static FeaturePlan compile(Map<String,String> root,Program program) throws IOException {
        var conditions=new Conditions(program.conditions(),program.items().keySet());
        Fields time=section(root,"time");
        Clock clock=new Clock(choice(time,"mode","fixed","real","vanilla","cycle"),ZoneId.of(time.string("timezone")),
                integer(time,"offset-ticks",-24000,24000),integer(time,"cycle-seconds",10,86400),
                choice(time,"weather","clear","rain","thunder"));
        time.done();
        var displays=new DisplayPlan(program);
        var board=displays.board(section(root,"scoreboard"));
        var tab=displays.tab(section(root,"tablist"));
        Fields c=section(root,"chat");
        var format=c.string("format");
        if (!format.contains("%chat_message%")) throw c.bad("格式必须包含 %chat_message%");
        String click=c.or("suggest","");
        if (!click.isEmpty() && !click.matches("/[a-z0-9_-]+ %player_name% ?")) throw c.bad("无效建议命令");
        Chat chat=new Chat(choice(c,"mode","local","off","proxy"),c.has("permission")?c.node():null,
                integer(c,"max-length",1,256),integer(c,"cooldown-ms",0,60000),
                integer(c,"repeat-ms",0,300000),new Template(format),new Template(c.string("hover")),click,
                c.has("condition")?conditions.compile(c.take("condition"),0):null,
                c.has("first-join")?new Template(c.string("first-join")):null,
                c.has("join")?new Template(c.string("join")):null,c.has("quit")?new Template(c.string("quit")):null,MessagePlan.social(c,conditions));
        c.done();
        Fields commands=section(root,"command");
        var names=new HashSet<>(List.of("spawn","menu","show","hide","visibility","fcl","fancraftlobby","scoreboard",
                "channel","global","msg","reply","ignore","unignore","announce","language","profile","settings","badge","vanish","playerctl","sit","lay","crawl","spin","ride","ipinfo","fclretry","server"));
        Map<String,Route> routes=new LinkedHashMap<>();
        for (Object entry:commands.list("routes")) {
            Fields f=new Fields(entry,"command/routes");
            String name=f.string("name");
            var aliases=f.has("aliases")?f.list("aliases").stream().map(String.class::cast).toList():List.<String>of();
            for (String cmd:java.util.stream.Stream.concat(java.util.stream.Stream.of(name),aliases.stream()).toList())
                if (!cmd.matches("[a-z][a-z0-9_-]{0,31}") || !names.add(cmd)) throw f.bad("命令冲突或无效 "+cmd);
            String action=f.string("action");
            if (!program.groups().containsKey(action)) throw f.bad("未知动作 "+action);
            var route=new Route(name,aliases,f.has("permission")?f.node():null,action,
                    f.has("argument")?choice(f,"argument","string","number","player"):"none",
                    integer(f,"cooldown-ms",0,60000),integer(f,"delay-ms",0,60000),f.flag("cancel-on-move"),f.flag("hidden"),
                    f.has("condition")?conditions.compile(f.take("condition"),0):null);
            f.done();
            routes.put(name,route);
        }
        commands.done();
        var messages=MessagePlan.read(root.containsKey("modules/announcement/config.yml")?
                section(root,"announcement"):new Fields(Map.of(),"announcement"),conditions,program);
        return new FeaturePlan(clock,board,tab,chat,messages,Map.copyOf(routes));
    }
}
