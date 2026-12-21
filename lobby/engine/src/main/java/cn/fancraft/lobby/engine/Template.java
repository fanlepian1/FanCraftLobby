package cn.fancraft.lobby.engine;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;

/** 标签只在预检时解析一次。替换项永远是纯文本，禁止进入点击和悬停标签参数。 */
public final class Template {
    private static final Pattern TOKEN=Pattern.compile("%([a-zA-Z][a-zA-Z0-9_.:-]{0,79})%");
    private static final Set<String> BUILTINS=Set.of("player_name","player_uuid","player_ping","player_version",
            "player_group","player_groups","player_prefix","player_suffix","player_title","player_title_id",
            "player_session","player_first_join","player_last_join","player_new","player_vanished",
            "region","regions","warp","flying","world_time","weather","chat_channel","chat_server","chat_target","language","pref_private","pref_mentions","pref_global","pref_sidebar","pref_chat","pref_announcements","pref_sounds","pref_particles","pref_holograms","pref_welcome",
            "player_visits","player_playtime","server_online","server_max","server_tps","memory_used","menu_page","menu_pages","menu_search","rank_position","rank_name","rank_value","hologram_page","hologram_pages",
            "welcome","interactions","action_group","action_source","repeat_index","sneaking","on_ground","health","menu_open","player_mode","hand","world","x","y","z","player_city","network_online","network_ready","visibility");
    // MiniMessage gradients can produce distinct component objects on successive parses.
    private final boolean needsRun;
    private final String source;
    private final Component base;
    private final Set<String> dependencies;

    public Template(String source) {
        this.source=source;
        if (source.length()>2048) throw new IllegalArgumentException("文本过长");
        String mode="mini";
        for (String prefix:List.of("legacy:","plain:","mini:")) if (source.startsWith(prefix)) {
            mode=prefix.substring(0,prefix.length()-1);
            source=source.substring(prefix.length());
            break;
        }
        var deps=new LinkedHashSet<String>();
        var matcher=TOKEN.matcher(source);
        while (matcher.find()) {
            var token=matcher.group(1);
            validate(token);
            if (mode.equals("mini") && source.lastIndexOf('<',matcher.start())>source.lastIndexOf('>',matcher.start()))
                throw new IllegalArgumentException("占位符禁止进入标签参数");
            deps.add(token);
        }
        dependencies=Set.copyOf(deps);
        needsRun=deps.stream().anyMatch(name->switch(name) {
            case "action_source","action_group","repeat_index","chat_message","argument","interactions" -> true;
            default -> name.startsWith("calc_") || name.startsWith("var_") ||
                    name.startsWith("time_") || name.startsWith("date_");
        });
        base=switch (mode) {
            case "legacy" -> LegacyComponentSerializer.legacyAmpersand().deserialize(source.replace('§','&'));
            case "plain" -> Component.text(source);
            default -> MiniMessage.miniMessage().deserialize(source);
        };
    }

    // Bind validation to one configuration compilation, including nested condition references.
    static final ScopedValue<java.util.function.Consumer<String>> FORMULAS=ScopedValue.newInstance();
    static void validate(String name) {
        if (name.matches("calc_[a-z][a-z0-9_]{0,47}")) {
            if (FORMULAS.isBound()) FORMULAS.get().accept(name.substring(5));
            return;
        }
        if (BUILTINS.contains(name) || Set.of("last_server","player_country","player_province","player_isp","chat_message","argument").contains(name) ||
                name.matches("server_[a-z0-9_-]+_(name|status|access|group|description|online|slots|max|motd|version|latency|bridge|tps|mspt|memory|uptime|platform|heaplimit|whitelist|players|age)|group_[a-z0-9_-]+_(online|ready|slots|max)|ext_[a-z0-9_]+")) return;
        if (name.startsWith("time_") || name.startsWith("date_")) {
            DateTimeFormatter.ofPattern(name.substring(5));
            return;
        }
        if (name.startsWith("var_")) {
            Variables.Key.parse(name.substring(4).replaceFirst("_","."));
            return;
        }
        throw new IllegalArgumentException("未知占位符 "+name);
    }
    boolean needsRun() { return needsRun; }
    public Set<String> dependencies() { return dependencies; }
    @Override public boolean equals(Object other) {
        return other instanceof Template t && source.equals(t.source);
    }
    @Override public int hashCode() { return source.hashCode(); }

    public Component render(Function<String,Object> values) { return render(values,null); }
    public Component render(Function<String,Object> values,Component playerName) {
        if (dependencies.isEmpty()) return base;
        return base.replaceText(builder -> builder.match(TOKEN).replacement((match,unused) -> {
            if (playerName!=null && match.group(1).equals("player_name")) return playerName;
            String value=Objects.toString(values.apply(match.group(1)),"?");
            return Component.text(value.substring(0,Math.min(value.length(),512)));
        }));
    }
}
