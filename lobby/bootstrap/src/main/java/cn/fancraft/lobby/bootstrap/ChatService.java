package cn.fancraft.lobby.bootstrap;

import cn.fancraft.lobby.bootstrap.Gameplay.User;
import cn.fancraft.lobby.engine.*;
import cn.fancraft.lobby.engine.MessagePlan.Channel;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.minestom.server.entity.Player;
import net.minestom.server.event.player.PlayerChatEvent;
import java.util.*;
import java.util.regex.Pattern;

/** All delivery is serialized by Gameplay. Only UUIDs, never Player instances, survive a conversation. */
final class ChatService {
    private final Gameplay host;
    private FeaturePlan plan;
    private long delivered,blocked,direct,relayed,ignored;
    private static final Pattern MENTION=Pattern.compile("(?<![a-zA-Z0-9_])@([a-zA-Z0-9_]{1,16})(?![a-zA-Z0-9_])");
    private static final class State {
        final LinkedHashMap<String,Long> recent=new LinkedHashMap<>();
        final ArrayDeque<Long> burst=new ArrayDeque<>();
        UUID reply;
        cn.fancraft.protocol.Wire.Privacy lastPrivacy;
        long nextSync;
        long last=Long.MIN_VALUE;
    }
    private final Map<UUID,State> states=new HashMap<>();
    ChatService(Gameplay host,FeaturePlan plan) { this.host=host;this.plan=plan; }
    private State state(User u) { return states.computeIfAbsent(u.player.getUuid(),id->new State()); }
    void leave(Player p) {
        states.remove(p.getUuid());
        for (var s:states.values()) if (p.getUuid().equals(s.reply)) s.reply=null;
    }
    void update(FeaturePlan next) {
        plan=next;
        // A missing or revoked channel must not redirect the next message to a public audience.
    }
    String diagnostics() { return " chats="+delivered+" chatBlocked="+blocked; }
    String stats() { return " privateMessages="+direct+" globalChats="+relayed+" ignored="+ignored; }
    private static List<String> ignores(User u) {
        if (!(u.preference("hub_ignored") instanceof List<?> list)) return List.of();
        return list.stream().filter(String.class::isInstance).map(String.class::cast).toList();
    }
    private static boolean ignores(User u,UUID id) {
        if (!(u.preference("hub_ignored") instanceof List<?> list) || list.isEmpty()) return false;
        for (var key:list) if (key instanceof String value && value.startsWith(id+"=")) return true;
        return false;
    }
    void changed(User u) {
        var s=states.get(u.player.getUuid());
        if (s!=null) s.nextSync=0;
        sync(u);
    }
    void sync(User u) {
        var generation=host.network.generation();
        if (generation==null) return;
        var state=state(u);
        long now=System.currentTimeMillis();
        if (now<state.nextSync) return;
        state.nextSync=now+500;
        var ids=new HashSet<UUID>();
        for (String entry:ignores(u)) {
            try { ids.add(UUID.fromString(entry.split("=",2)[0])); }
            catch (IllegalArgumentException ignored) { /* old invalid preference */ }
            if (ids.size()==32) break;
        }
        var old=state.lastPrivacy;
        boolean chat=u.option("chat") && plan.chat().mode().equals("local");
        var packet=new cn.fancraft.protocol.Wire.Privacy(generation,u.player.getUuid(),
                old==null || now-old.time()>=5000?now:old.time(),
                chat && plan.chat().social().direct() && u.option("private"),
                chat && allowed(u,plan.chat().social().channels().get("global")),
                u.option("announcements"),u.muted || !chat ||
                plan.chat().permission()!=null && !u.allowed(plan.chat().permission()),
                Boolean.TRUE.equals(u.read("player_vanished")),ids);
        if (packet.equals(old)) return;
        state.lastPrivacy=new cn.fancraft.protocol.Wire.Privacy(generation,packet.player(),now,packet.direct(),
                packet.global(),packet.notices(),packet.muted(),packet.hidden(),ids);
        u.player.sendPluginMessage(cn.fancraft.protocol.Wire.SOCIAL_CHANNEL,
                cn.fancraft.protocol.Wire.encode(state.lastPrivacy));
    }
    private void ignore(User u,String name,boolean remove) {
        var list=new ArrayList<>(ignores(u));
        if (name.isBlank()) {
            u.player.sendMessage("已屏蔽 "+list.stream().map(v->v.substring(v.indexOf('=')+1)).toList());return;
        }
        var target=host.current(host.online(name));
        if (remove) {
            if (!list.removeIf(v->v.substring(v.indexOf('=')+1).equalsIgnoreCase(name)
                    || target!=null && v.startsWith(target.player.getUuid()+"="))) return;
        } else {
            if (target==null || target==u || !u.canSee(target.player) || list.size()>=32 || ignores(u,target.player.getUuid())) {
                u.player.sendMessage("无法添加，最多屏蔽 32 人。");return;
            }
            list.add(target.player.getUuid()+"="+target.player.getUsername());
        }
        u.save("hub_ignored",list);
        changed(u);
        u.player.sendMessage(remove?"已解除屏蔽。":"已屏蔽。");
    }
    private Component text(User u,String key,String fallback,String name,String message) {
        var templates=plan.chat().social().feedback().get(key);
        if (templates==null) return Component.text(fallback);
        var template=MessagePlan.localize(templates,u.language(),plan.messages().locale());
        return u.engine.render(template,Map.of("chat_target",name,"chat_message",message));
    }
    private boolean fail(User u,String key,String fallback) {
        blocked++;
        u.player.sendMessage(text(u,key,fallback,"",""));
        return false;
    }
    private boolean filtered(String normalized) {
        for (String word:plan.chat().social().blocked()) if (normalized.contains(word)) return true;
        return false;
    }
    private boolean accept(User u,String input) {
        var chat=plan.chat();
        if (!chat.mode().equals("local") || u.muted || !u.option("chat") ||
                chat.permission()!=null && !u.allowed(chat.permission()) || !u.matches(chat.condition(),null,input))
            return fail(u,"denied","当前不能发言。");
        String key=MessagePlan.normalize(input);
        if (key.isEmpty() || input.codePointCount(0,input.length())>chat.length() || input.codePoints().anyMatch(Character::isISOControl))
            return fail(u,"limited","消息为空或过长。");
        var s=state(u);
        long now=System.nanoTime()/1_000_000;
        while (!s.burst.isEmpty() && now-s.burst.peekFirst()>=chat.social().window()) s.burst.removeFirst();
        if (!u.allowed("fcl.chat.bypass")) {
            if (s.burst.size()>=chat.social().burst() || s.last!=Long.MIN_VALUE && now-s.last<chat.delay()
                    || s.recent.containsKey(key) && now-s.recent.get(key)<chat.repeat())
                return fail(u,"limited","消息重复或发送过快。");
            s.burst.addLast(now);
            s.last=now;
            s.recent.remove(key);
            s.recent.put(key,now);
            if (s.recent.size()>32) s.recent.pollFirstEntry();
        }
        if (filtered(key)) return fail(u,"filtered","请修改消息内容。");
        return true;
    }
    private boolean allowed(User u,Channel c) {
        return c!=null && (c.permission()==null || u.allowed(c.permission())) &&
                (!c.id().equals("global") || u.option("global"));
    }
    private static Set<String> mentions(String input) {
        if (input.indexOf('@')<0) return Set.of();
        var found=new HashSet<String>();
        var matcher=MENTION.matcher(input);
        while (found.size()<5 && matcher.find()) found.add(matcher.group(1).toLowerCase(Locale.ROOT));
        return found;
    }
    private void mention(User viewer,String name,Set<String> targets) {
        if (!targets.contains(viewer.player.getUsername().toLowerCase(Locale.ROOT)) || !viewer.option("mentions")) return;
        viewer.inbox.effect("actionbar",text(viewer,"mention",name+" 提到了你",name,""),2500);
    }
    void chat(PlayerChatEvent event) {
        var u=host.current(event.getPlayer());
        var chat=plan.chat();
        event.setCancelled(true);
        if (u==null || chat.mode().equals("proxy")) return;
        var c=chat.social().channels().get(u.channel);
        if (!allowed(u,c)) { fail(u,"denied","频道已不可用，请用 /channel local 切换。");return; }
        String input=event.getRawMessage().strip();
        if (c.id().equals("global")) { global(u,input);return; }
        if (!accept(u,input)) return;
        var format=c.format();
        if (format==null) for (var style:chat.social().styles()) if (u.matches(style.condition(),null,input)) {
            format=style.format();break;
        }
        String username=u.player.getUsername();
        Component name=Component.text(username).hoverEvent(u.render(chat.hover()));
        if (!chat.click().isEmpty()) name=name.clickEvent(ClickEvent.suggestCommand(chat.click().replace("%player_name%",username)));
        var targets=mentions(input);
        event.getRecipients().removeIf(p->{
            var viewer=host.current(p);
            if (viewer==null || !viewer.option("chat") || !viewer.canSee(u.player) || !allowed(viewer,c)
                    || c.radius()>0 && u.player.getPosition().distanceSquared(p.getPosition())>c.radius()*c.radius()) return true;
            if (ignores(viewer,u.player.getUuid())) { ignored++;return true; }
            if (u!=viewer) mention(viewer,username,targets);
            return false;
        });
        var message=u.chat(format==null?chat.format():format,input,name);
        if (!c.id().equals("local") && c.format()==null) message=Component.text("["+c.id()+"] ").append(message);
        event.setFormattedMessage(message);
        delivered++;
        event.setCancelled(false);
    }
    private void global(User sender,String input) {
        var channel=plan.chat().social().channels().get("global");
        if (!allowed(sender,channel) || Boolean.TRUE.equals(sender.read("player_vanished"))) {
            fail(sender,"denied","全局频道不可用。");return;
        }
        if (accept(sender,input) && !host.network.global(sender.player,input))
            fail(sender,"unavailable","代理连接不可用。");
    }
    void relay() {
        for (int i=0;i<16;i++) {
            var line=host.network.pollChat();
            if (line==null) return;
            var channel=plan.chat().social().channels().get("global");
            if (channel==null || !plan.chat().mode().equals("local") || filtered(MessagePlan.normalize(line.text()))
                    || line.text().codePointCount(0,line.text().length())>plan.chat().length()) continue;
            var targets=mentions(line.text());
            var sender=host.current(host.online(line.name()));
            for (var u:host.audience()) if (u.active() && line.viewers().contains(u.player.getUuid()) && allowed(u,channel)
                    && u.option("chat") && !ignores(u,line.sender()) && (sender==null || u.canSee(sender.player))) {
                var content=channel.format()==null?Component.text("[全局/"+line.server()+"] "+line.name()+" › "+line.text()):
                        channel.format().render(Map.of("player_name",line.name(),"player_uuid",line.sender().toString(),
                                "chat_channel","global","chat_server",line.server(),"chat_message",line.text())::get);
                u.player.sendMessage(content);
                if (!u.player.getUuid().equals(line.sender())) mention(u,line.name(),targets);
            }
            relayed++;
        }
    }
    private void direct(User u,User other,String input) {
        if (!plan.chat().social().direct() || !u.option("private") || other==null || other==u
                || !other.option("chat") || !other.option("private") || !other.canSee(u.player) || !u.canSee(other.player)
                || ignores(u,other.player.getUuid()) || ignores(other,u.player.getUuid())) {
            fail(u,"unavailable","该玩家无法接收私聊。");return;
        }
        if (!accept(u,input)) return;
        var from=u.player.getUsername();
        var to=other.player.getUsername();
        u.player.sendMessage(text(u,"sent","[我 → "+to+"] "+input,to,input));
        other.player.sendMessage(text(other,"received","["+from+" → 我] "+input,from,input));
        state(u).reply=other.player.getUuid();
        state(other).reply=u.player.getUuid();
        direct++;
    }
    void command(User u,String command,String args) {
        var channels=plan.chat().social().channels();
        switch(command) {
            case "channel" -> {
                if (args.isBlank()) u.player.sendMessage("当前 "+u.channel+" · 可用 "+
                        channels.values().stream().filter(c->allowed(u,c)).map(Channel::id).toList());
                else if (!allowed(u,channels.get(args))) fail(u,"denied","无权使用该频道。");
                else { u.channel=args;u.player.sendMessage("已切换发送频道 "+args); }
            }
            case "ignore","unignore" -> ignore(u,args,command.equals("unignore"));
            case "msg" -> {
                var parts=args.split(" +",2);
                if (parts.length!=2) { u.player.sendMessage("/msg 玩家 消息");return; }
                direct(u,host.current(host.online(parts[0])),parts[1].strip());
            }
            case "reply" -> {
                UUID reply=state(u).reply;
                direct(u,host.audience().stream().filter(t->t.active() && t.player.getUuid().equals(reply)).findFirst().orElse(null),args);
            }
            case "global" -> global(u,args);
            case "announce" -> u.player.sendMessage(host.announce(args)?"公告已提交。":"未知公告 ID。");
            case "language" -> {
                String code=args.toLowerCase(Locale.ROOT).replace('-','_');
                if (code.matches("[a-z]{2,3}(_[a-z]{2,4})?|auto")) { u.save("hub_language",code);u.view.invalidate(); }
                u.player.sendMessage("Language · "+u.language()+" · /language auto");
            }
        }
    }
}
