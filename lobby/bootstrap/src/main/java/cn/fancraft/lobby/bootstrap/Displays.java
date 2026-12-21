package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.*;
import net.kyori.adventure.text.Component;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.*;
import net.minestom.server.scoreboard.Sidebar;
import net.minestom.server.network.packet.server.play.PlayerInfoUpdatePacket;
import static net.minestom.server.network.packet.server.play.PlayerInfoUpdatePacket.*;
import java.time.Instant;
import java.util.*;
import cn.fancraft.lobby.api.FCLExtension.RankingEntry;
import static cn.fancraft.lobby.engine.DisplayPlan.*;

/** Shared timer. Tab names render once per subject, with separate visibility per observer. */
final class Displays {
    private final LobbyWorld world;
    private FeaturePlan plan;
    private String weather;
    // These inputs are stable while a single player's labels are drawn under the gameplay lock.
    private static final Set<String> LOCAL_TEXT=Set.of("player_name","player_uuid","player_group",
            "player_groups","player_title","player_title_id","player_prefix","player_suffix","player_visits",
            "server_online","server_max","player_version","player_first_join","player_last_join");
    private int phase;
    private long start;
    private long now,nextNames,boardChanges,tabRows,headers;
    String diagnostics() { return " boardChanges="+boardChanges+" tabRows="+tabRows+" tabHeaders="+headers; }
    Displays(LobbyWorld world,FeaturePlan plan) {
        this.world=world;
        replace(plan);
    }
    void replace(FeaturePlan next) {
        boolean clockChanged=plan==null || !plan.clock().equals(next.clock());
        plan=next;
        nextNames=0;
        if (!clockChanged) return;
        start=System.nanoTime();
        var clock=plan.clock();
        weather(clock.weatherAt(Instant.now()));
        world.instance.setTimeRate(clock.mode().equals("vanilla")?1:0);
        world.instance.setTime(clock.ticks(Instant.now(),0,world.settings.time()));
    }
    private void weather(String next) {
        if (next.equals(weather)) return;
        weather=next;
        world.instance.setWeather(switch (next) {
            case "rain" -> Weather.RAIN;
            case "thunder" -> Weather.THUNDER;
            default -> Weather.CLEAR;
        },1);
    }
    String weather() { return weather; }
    void tick() {
        var clock=plan.clock();
        if (!clock.schedule().isEmpty()) weather(clock.weatherAt(Instant.now()));
        if (clock.mode().equals("real") || clock.mode().equals("cycle")) {
            long t=clock.ticks(Instant.now(),(System.nanoTime()-start)/1_000_000,world.settings.time());
            if (world.instance.getTime()!=t) world.instance.setTime(t);
        }
    }
    void pulse(List<View> views,long time) {
        now=time;
        if (views.isEmpty()) return;
        boolean names=now>=nextNames;
        for (View v:views) {
            if (v.dirty) names=true;
            if (v.dirty || now>=v.nextBoard) v.board();
            if (v.dirty || now>=v.nextHeader) v.header();
            v.dirty=false;
        }
        if (!plan.tab().enabled() || !names) return;
        nextNames=plan.tab().name().next(now);
        for (var v:views) v.formatName();
        var sorted=new ArrayList<>(views);
        sorted.sort(this::compare);
        for (var v:views) v.tab(sorted);
    }
    private int compare(View a,View b) {
        for (String key:plan.tab().sort()) {
            boolean desc=key.startsWith("-");
            int diff=switch(desc?key.substring(1):key) {
                case "name" -> String.CASE_INSENSITIVE_ORDER.compare(a.player.getUsername(),b.player.getUsername());
                case "ping" -> Integer.compare(a.player.getLatency(),b.player.getLatency());
                case "visits" -> Long.compare(a.visits,b.visits);
                case "playtime" -> Long.compare(a.playtime,b.playtime);
                default -> Integer.compare(a.priority,b.priority);
            };
            if (diff!=0) return desc?-Integer.signum(diff):diff;
        }
        return a.player.getUuid().compareTo(b.player.getUuid());
    }
    private record Row(boolean listed,int order,Component name,boolean hat) {}
    private record Score(Component text,Sidebar.NumberFormat number) {}
    private record Source(String name,String provider) {}
    static long offset(int phase,long interval) {
        return phase%Math.clamp(interval/100,1,10)*100L;
    }
    final class View {
        private final int slot=Math.floorMod(phase++,10);
        private final Map<Template,Component> text=new HashMap<>();
        private long pulse=-1;
        long offset(long interval) { return Displays.offset(slot,interval); }
        Component label(Line line,long elapsed,long cycle,int page,int pages) {
            var template=line.frames().at(elapsed);
            if (line.rank()==null && LOCAL_TEXT.containsAll(template.dependencies())) {
                if (pulse!=cycle) { pulse=cycle; text.clear(); }
                var known=text.get(template);
                if (known!=null) return known;
                var value=user.render(template);
                if (text.size()<64) text.put(template,value);
                return value;
            }
            return render(line,elapsed,Map.of("hologram_page",page,"hologram_pages",pages),false);
        }
        private final Player player;
        private final Gameplay.User user;
        private final Map<UUID,Row> rows=new HashMap<>();
        private final Map<Source,List<RankingEntry>> rankings=new HashMap<>();
        private final Score[] scores=new Score[15];
        private final long[] due=new long[15];
        private long nextBoard,nextTitle,nextHeader,nextTop,nextBottom,rankExpiry,visits,playtime;
        private int priority;
        private Sidebar sidebar;
        private Sheet selected;
        private Banner banner;
        private Component name,header,footer;
        private boolean dirty=true;
        long revision;
        boolean enabled;
        View(Gameplay.User user,boolean enabled) {
            this.player=user.player;
            this.user=user;
            this.enabled=enabled;
        }
        void invalidate() {
            revision++;
            dirty=true;
            rankings.clear();
            text.clear();
        }
        Component render(Line line,long elapsed,Map<String,Object> extra,boolean right) {
            var template=right?line.right():line.frames().at(elapsed);
            var rank=line.rank();
            if (rank!=null) {
                if (now>=rankExpiry) { rankings.clear(); rankExpiry=now+1000; }
                var values=rankings.computeIfAbsent(new Source(rank.source(),rank.provider()),k->user.ranks(rank));
                if (values.size()<rank.position()) return right?Component.empty():user.render(rank.empty());
                var value=values.get(rank.position()-1);
                extra=new HashMap<>(extra);
                extra.put("rank_position",rank.position());
                extra.put("rank_name",value.name());
                extra.put("rank_value",value.value());
            }
            return extra.isEmpty()?user.render(template):user.engine.render(template,extra);
        }
        private <T> T choose(T base,List<T> profiles,long rotation,java.util.function.Function<T,HubPlan.Guard> condition) {
            if (profiles.isEmpty()) return base;
            List<T> active=null;
            for (T profile:profiles) if (user.passes(condition.apply(profile))) {
                if (rotation==0) return profile;
                if (active==null) active=new ArrayList<>();
                active.add(profile);
            }
            return active==null?base:active.get((int)(now/rotation%active.size()));
        }
        private long review(long rotation) {
            return rotation==0?now+1000:Math.min(now+1000,now-now%rotation+rotation);
        }
        void board() {
            var cfg=plan.board();
            nextBoard=review(cfg.rotation());
            if (!enabled || !cfg.enabled() || !user.passes(cfg.base().guard())) { clearBoard(); return; }
            var sheet=choose(cfg.base(),cfg.profiles(),cfg.rotation(),Sheet::guard);
            boolean reset=dirty || sheet!=selected;
            selected=sheet;
            boolean create=sidebar==null;
            if (create || reset || now>=nextTitle) {
                Component title=user.render(sheet.title().at(now));
                if (create) { sidebar=new Sidebar(title); boardChanges++; }
                else if (!title.equals(sidebar.getTitle())) { sidebar.setTitle(title); boardChanges++; }
                nextTitle=sheet.title().next(now);
            }
            nextBoard=Math.min(nextBoard,nextTitle);
            for (int i=0;i<scores.length;i++) {
                Line line=i<sheet.lines().size()?sheet.lines().get(i):null;
                if (line==null) {
                    if (scores[i]!=null) score(i,null);
                    continue;
                }
                if (reset || create || now>=due[i]) {
                    due[i]=line.frames().next(now);
                    if (!user.passes(line.guard())) score(i,null);
                    else {
                        var number=line.right()!=null?Sidebar.NumberFormat.fixed(render(line,now,Map.of(),true)):
                                sheet.numbers()?null:Sidebar.NumberFormat.blank();
                        score(i,new Score(render(line,now,Map.of(),false),number));
                    }
                }
                nextBoard=Math.min(nextBoard,due[i]);
            }
            if (create) sidebar.addViewer(player);
        }
        private void score(int i,Score next) {
            Score old=scores[i];
            if (Objects.equals(old,next)) return;
            String id="fcl"+i;
            if (next==null) sidebar.removeLine(id);
            else if (old==null) sidebar.createLine(new Sidebar.ScoreboardLine(id,next.text(),15-i,next.number()));
            else {
                if (!old.text().equals(next.text())) sidebar.updateLineContent(id,next.text());
                if (!Objects.equals(old.number(),next.number())) sidebar.updateLineNumberFormat(id,next.number());
            }
            boardChanges++;
            scores[i]=next;
        }
        void clearBoard() {
            if (sidebar!=null) sidebar.removeViewer(player);
            sidebar=null;
            selected=null;
            Arrays.fill(scores,null);
        }
        void header() {
            var cfg=plan.tab();
            nextHeader=review(cfg.rotation());
            if (!cfg.enabled()) {
                if (header!=null) {
                    player.sendPlayerListHeaderAndFooter(Component.empty(),Component.empty());
                    var restore=new ArrayList<Entry>();
                    for (var target:net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayers())
                        if (rows.containsKey(target.getUuid())) restore.add(entry(target,new Row(true,0,null,true)));
                    send(restore);
                    rows.clear();
                    header=footer=null;
                    banner=null;
                }
                return;
            }
            var next=user.passes(cfg.base().guard())?choose(cfg.base(),cfg.profiles(),cfg.rotation(),Banner::guard):null;
            boolean reset=dirty || banner!=next;
            banner=next;
            Component h=header,f=footer;
            if (next==null) h=f=Component.empty();
            else {
                if (reset || now>=nextTop) {
                    h=user.render(next.headers().at(now));
                    nextTop=next.headers().next(now);
                }
                if (reset || now>=nextBottom) {
                    f=user.render(next.footers().at(now));
                    nextBottom=next.footers().next(now);
                }
                nextHeader=Math.min(nextHeader,Math.min(nextTop,nextBottom));
            }
            if (!h.equals(header) || !f.equals(footer)) {
                player.sendPlayerListHeaderAndFooter(h,f);
                headers++;
            }
            header=h; footer=f;
        }
        void formatName() {
            var cfg=plan.tab();
            name=user.render(cfg.name().at(now));
            visits=((Number)user.read("player_visits")).longValue();
            playtime=((Number)user.read("player_playtime")).longValue();
            priority=0;
            for (var group:cfg.groups()) if (user.passes(group.guard())) {
                name=user.render(group.prefix()).append(name).append(user.render(group.suffix()));
                priority=group.priority();
                break;
            }
        }
        void tab(List<View> subjects) {
            var cfg=plan.tab();
            List<Entry> changes=null;
            int order=subjects.size();
            for (var subject:subjects) {
                var target=subject.player;
                boolean listed=target==player?cfg.self():user.canSee(target) && (!cfg.visibility()||user.visible(target));
                Component display=listed?subject.name:null;
                int position=listed?order--:0;
                var prev=rows.get(target.getUuid());
                if (prev!=null && prev.listed()==listed && prev.order()==position && prev.hat()==cfg.hat()
                        && Objects.equals(display,prev.name())) continue;
                var row=new Row(listed,position,display,cfg.hat());
                rows.put(target.getUuid(),row);
                if (changes==null) changes=new ArrayList<>();
                changes.add(entry(target,row));
            }
            if (changes!=null) send(changes);
        }
        private Entry entry(Player target,Row row) {
            return new Entry(target.getUuid(),target.getUsername(),List.of(),row.listed(),0,target.getGameMode(),
                    row.name(),null,row.order(),row.hat());
        }
        private void send(List<Entry> changed) {
            if (!changed.isEmpty() && player.isOnline()) {
                player.sendPacket(new PlayerInfoUpdatePacket(EnumSet.of(Action.UPDATE_LISTED,Action.UPDATE_DISPLAY_NAME,
                        Action.UPDATE_LIST_ORDER,Action.UPDATE_HAT),changed));
                tabRows+=changed.size();
            }
        }
        void forget(UUID id) { rows.remove(id); invalidate(); }
    }
}
