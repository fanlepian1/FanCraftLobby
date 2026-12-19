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
import java.util.function.Function;

/** Shared timer. Tab names render once per subject, with separate visibility per observer. */
final class Displays {
    private final LobbyWorld world;
    private FeaturePlan plan;
    private long start;
    private long second;
    Displays(LobbyWorld world,FeaturePlan plan) {
        this.world=world;
        replace(plan);
    }
    void replace(FeaturePlan next) {
        boolean clockChanged=plan==null || !plan.clock().equals(next.clock());
        plan=next;
        second=0;
        if (!clockChanged) return;
        start=System.nanoTime();
        var clock=plan.clock();
        world.instance.setWeather(switch (clock.weather()) {
            case "rain" -> Weather.RAIN;
            case "thunder" -> Weather.THUNDER;
            default -> Weather.CLEAR;
        },1);
        world.instance.setTimeRate(clock.mode().equals("vanilla")?1:0);
        world.instance.setTime(clock.ticks(Instant.now(),0,world.settings.time()));
    }
    void tick(Collection<View> views,int factor) {
        var clock=plan.clock();
        if (clock.mode().equals("real") || clock.mode().equals("cycle")) {
            long t=clock.ticks(Instant.now(),(System.nanoTime()-start)/1_000_000,world.settings.time());
            if (world.instance.getTime()!=t) world.instance.setTime(t);
        }
        var tab=plan.tab();
        if (second%(plan.board().interval()*factor)==0) for (View v:views) v.board();
        if (tab.enabled() && second%(tab.interval()*factor)==0) {
            var sorted=views.stream().sorted(Comparator.comparing(v->v.player.getUsername(),String.CASE_INSENSITIVE_ORDER)).toList();
            for (View subject:sorted) subject.name=subject.render.apply(tab.name());
            for (View v:sorted) v.tab(sorted);
        }
        second++;
    }
    private record Row(boolean listed,int order,Component name) {}
    final class View {
        private final Player player;
        private final Function<Template,Component> render;
        private final java.util.function.Predicate<Player> visible;
        private final Map<UUID,Row> rows=new HashMap<>();
        private final List<Component> lines=new ArrayList<>();
        private Sidebar sidebar;
        private Component name,header,footer;
        boolean enabled;
        View(Player player,Function<Template,Component> render,java.util.function.Predicate<Player> visible,boolean enabled) {
            this.player=player;
            this.render=render;
            this.visible=visible;
            this.enabled=enabled;
        }
        private Component frame(List<Template> frames,int interval) {
            return render.apply(frames.get((int)(second/interval%frames.size())));
        }
        void board() {
            var cfg=plan.board();
            if (!enabled || !cfg.enabled()) { clearBoard(); return; }
            Component title=frame(cfg.titles(),cfg.interval());
            boolean create=sidebar==null;
            if (create) sidebar=new Sidebar(title);
            else if (!title.equals(sidebar.getTitle())) sidebar.setTitle(title);
            for (int i=0;i<cfg.lines().size();i++) {
                String id="fcl"+i;
                Component content=render.apply(cfg.lines().get(i));
                if (create) {
                    sidebar.createLine(new Sidebar.ScoreboardLine(id,content,15-i,
                            cfg.numbers()?null:Sidebar.NumberFormat.blank()));
                    lines.add(content);
                } else if (!lines.get(i).equals(content)) {
                    sidebar.updateLineContent(id,content);
                    lines.set(i,content);
                }
            }
            if (create) sidebar.addViewer(player);
        }
        void clearBoard() {
            if (sidebar!=null) sidebar.removeViewer(player);
            sidebar=null;
            lines.clear();
        }
        void tab(List<View> subjects) {
            var cfg=plan.tab();
            Component h=frame(cfg.headers(),cfg.interval()),f=frame(cfg.footers(),cfg.interval());
            if (!h.equals(header) || !f.equals(footer)) player.sendPlayerListHeaderAndFooter(h,f);
            header=h; footer=f;
            var changes=new ArrayList<Entry>();
            int order=subjects.size();
            for (var subject:subjects) {
                var target=subject.player;
                boolean listed=target==player?cfg.self():!cfg.visibility()||visible.test(target);
                var row=new Row(listed,order--,subject.name);
                if (!row.equals(rows.put(target.getUuid(),row))) changes.add(entry(target,row));
            }
            send(changes);
        }
        private Entry entry(Player target,Row row) {
            return new Entry(target.getUuid(),target.getUsername(),List.of(),row.listed(),0,target.getGameMode(),
                    row.name(),null,row.order(),true);
        }
        private void send(List<Entry> changed) {
            if (!changed.isEmpty() && player.isOnline()) player.sendPacket(new PlayerInfoUpdatePacket(
                    EnumSet.of(Action.UPDATE_LISTED,Action.UPDATE_DISPLAY_NAME,Action.UPDATE_LIST_ORDER),changed));
        }
        void forget(UUID id) { rows.remove(id); }
        void clear(Collection<View> views) {
            clearBoard();
            if (header!=null && player.isOnline()) {
                player.sendPlayerListHeaderAndFooter(Component.empty(),Component.empty());
                send(views.stream().map(v -> entry(v.player,new Row(true,0,null))).toList());
            }
            rows.clear();
            header=footer=null;
        }
    }
}
