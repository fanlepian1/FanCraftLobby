package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.engine.MessagePlan;
import cn.fancraft.lobby.engine.MessagePlan.Notice;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import java.time.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** One shared rotation clock, wall-clock appointments, no per-player scheduler tasks. */
final class Bulletins {
    private MessagePlan plan;
    private int index=-1;
    private long next,lastMinute=Long.MIN_VALUE;
    private long shown,queued,dropped;
    Bulletins(MessagePlan plan) { this.plan=plan; }
    void reload(MessagePlan updated) {
        plan=updated;
        index=-1;
        next=0;
    }
    String diagnostics() { return " notices="+shown+" noticeQueued="+queued+" noticeDropped="+dropped; }
    void tick(Collection<Gameplay.User> users,long now,Instant clock) {
        long minute=clock.getEpochSecond()/60;
        if (minute!=lastMinute) {
            lastMinute=minute;
            if (!plan.schedule().isEmpty()) {
                var current=clock.atZone(plan.zone());
                var fired=new HashSet<String>();
                for (var alarm:plan.schedule()) if (alarm.matches(current) && fired.add(alarm.id()))
                    broadcast(users,alarm.id(),now);
            }
        }
        int size=plan.rotation().size();
        if (size==0 || users.isEmpty()) { next=0;return; }
        if (next==0) next=now+plan.interval();
        if (now<next) return;
        next=now+plan.interval();
        if (plan.random() && size>1) {
            int pick=ThreadLocalRandom.current().nextInt(index<0?size:size-1);
            index=index>=0 && pick>=index?pick+1:pick;
        } else index=(index+1)%size;
        broadcast(users,plan.rotation().get(index),now);
    }
    boolean broadcast(Collection<Gameplay.User> users,String id,long now) {
        var notice=plan.notices().get(id);
        if (notice==null) return false;
        for (var user:List.copyOf(users)) if (user.active()) user.inbox.offer(notice,now);
        return true;
    }
    record Entry(Notice notice,int priority,long expires) {}
    static final class Lane {
        int priority;
        long end,refresh;
        Component action;
        BossBar bar;
        final List<Entry> waiting=new ArrayList<>();
        boolean enqueue(Notice n,long now) {
            waiting.removeIf(entry->entry.expires()<=now || entry.notice().id().equals(n.id()));
            waiting.add(new Entry(n,n.priority(),now+30000));
            waiting.sort(Comparator.comparingInt(Entry::priority).reversed());
            if (waiting.size()<=6) return true;
            waiting.removeLast();
            return false;
        }
    }
    final class Inbox {
        private final Gameplay.User user;
        private final Map<String,Lane> lanes=new HashMap<>();
        Inbox(Gameplay.User user) { this.user=user; }
        private boolean eligible(Notice n) {
            return (n.important() || user.option("announcements")) && user.matches(n.condition());
        }
        boolean send(String key) {
            var notice=plan.notices().get(key);
            if (notice==null || notice.action()!=null || !eligible(notice)) return false;
            submit(notice,System.nanoTime()/1_000_000);
            return true;
        }
        void offer(Notice n,long now) {
            if (eligible(n)) submit(n,now);
        }
        private void submit(Notice n,long now) {
            if (!n.type().equals("chat")) {
                var lane=lanes.computeIfAbsent(n.type(),k->new Lane());
                if (now<lane.end && lane.priority>=n.priority()) {
                    if (!lane.enqueue(n,now)) dropped++;
                    queued++;
                    return;
                }
                lane.waiting.removeIf(entry->entry.notice().id().equals(n.id()));
            }
            show(n,now);
        }
        private void show(Notice n,long now) {
            var text=user.render(MessagePlan.localize(n.text(),user.language(),plan.locale()));
            if (n.type().equals("chat")) user.player.sendMessage(text);
            else display(n.type(),text,n.duration(),n.priority(),now);
            shown++;
            if (n.sound()!=null) user.effect("sound",n.sound(),null,null);
            if (n.action()!=null) user.start(n.action(),false,"announcement",n.id());
        }
        void effect(String type,Component text,long duration) {
            display(type,text,duration,50,System.nanoTime()/1_000_000);
        }
        private void display(String type,Component text,long duration,int priority,long now) {
            var lane=lanes.computeIfAbsent(type.equals("subtitle")?"title":type,k->new Lane());
            if (now<lane.end && lane.priority>priority) { dropped++;return; }
            finish(lane);
            lane.end=now+duration;
            lane.priority=priority;
            switch(type) {
                case "actionbar" -> {
                    lane.action=text;
                    lane.refresh=now+1500;
                    user.player.sendActionBar(text);
                }
                case "bossbar" -> {
                    lane.bar=BossBar.bossBar(text,1,BossBar.Color.BLUE,BossBar.Overlay.PROGRESS);
                    user.player.showBossBar(lane.bar);
                }
                default -> {
                    boolean sub=type.equals("subtitle");
                    user.player.showTitle(Title.title(sub?Component.empty():text,sub?text:Component.empty(),
                            Title.Times.times(Duration.ZERO,Duration.ofMillis(duration),Duration.ZERO)));
                }
            }
        }
        private void finish(Lane lane) {
            if (lane.bar!=null && user.player.isOnline()) user.player.hideBossBar(lane.bar);
            lane.bar=null;
            lane.action=null;
            lane.end=0;
        }
        void pulse(long now) {
            if (lanes.isEmpty()) return;
            lanes.values().removeIf(lane->lane.end==0 && lane.waiting.isEmpty());
            if (lanes.isEmpty()) return;
            for (var lane:List.copyOf(lanes.values())) {
                if (now<lane.end) {
                    if (lane.action!=null && now>=lane.refresh) {
                        user.player.sendActionBar(lane.action);
                        lane.refresh=now+1500;
                    }
                    continue;
                }
                if (lane.action!=null) user.player.sendActionBar(Component.empty());
                finish(lane);
                while (!lane.waiting.isEmpty()) {
                    var entry=lane.waiting.removeFirst();
                    if (entry.expires()>now && eligible(entry.notice())) {
                        show(entry.notice(),now);
                        break;
                    }
                    dropped++;
                }
            }
        }
        void clear() {
            lanes.forEach((type,lane)->{
                if (user.player.isOnline() && lane.end!=0) {
                    if (lane.action!=null) user.player.sendActionBar(Component.empty());
                    if (type.equals("title")) user.player.clearTitle();
                }
                finish(lane);
            });
            lanes.clear();
        }
    }
}
