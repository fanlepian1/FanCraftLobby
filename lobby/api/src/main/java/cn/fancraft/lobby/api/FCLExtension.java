package cn.fancraft.lobby.api;

import java.nio.file.Path;
import java.util.*;
import java.util.function.BiConsumer;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.entity.Player;

/** Experimental, bound to the host Minestom build. Callbacks must not block the game thread. */
public interface FCLExtension extends AutoCloseable {
    enum EventType { READY, JOIN, LEAVE, RELOADED, STOPPING }
    /** Immutable event. Player id is present only on JOIN and LEAVE. */
    record Event(EventType type,UUID player,Set<String> changes) {
        public Event { changes=Set.copyOf(changes); }
    }
    interface Context {
        /** Register during enable. The host closes the listener when this module stops. */
        default Registration listen(EventType type,java.util.function.Consumer<Event> callback) {
            throw new UnsupportedOperationException("Requires API 0.17");
        }
        /** Available services of an explicitly declared dependency. */
        default Set<String> services(String provider) { return Set.of(); }
        /** 本扩展的稳定名称。注册只允许在 enable 期间进行。 */
        String name();
        Path directory();
        boolean allowed(Player player,String permission);
        default boolean interaction(Player player,String rule) { return true; }
        /** 交由宿主在停用时逆序释放。返回的句柄可提前关闭，重复关闭无效。 */
        Registration own(Runnable release);
        /** 共享秒级调度器。回调不可执行阻塞 I/O。 */
        Registration every(int seconds,Runnable callback);
        /** 服务名在当前扩展内唯一。消费者须声明依赖，提供者不可用时得到空值。 */
        void publish(String key,java.util.function.UnaryOperator<String> service);
        Optional<String> query(String provider,String key,String input);
        boolean trustedForwarding();
        Map<String,Object> config();
        void command(String name,String permission,BiConsumer<Player,String> action);
        Object preference(Player player,String key);
        void preference(Player player,String key,boolean value);
        boolean visible(Player viewer,Player subject);
        Player online(String name);
        /** Request an early refresh after a provider's data changes. */
        default void refreshDisplays(Player player) {}
        default boolean openMenu(Player player,String menu) { return false; }
    }
    interface Registration extends AutoCloseable {
        @Override void close();
    }
    /** 描述及静态配置预检。尚不能注册运行资源。 */
    default void load(Map<String,Object> config) {}
    void enable(Context context);
    default void join(Player p) {}
    default void leave(Player p) {}
    default void reset(Player p) {}
    default void shift(Player p) {}
    default void block(Player p,BlockVec pos) {}
    default void target(Player p,Player other) {}
    default Object placeholder(Player p,String key) { return null; }
    /** 在配置的候选图标中选出可见条目，返回从 0 开始的下标。 */
    default Set<Integer> menuEntries(Player player,String menu,int candidates) { return Set.of(); }
    /** 仅选择已校验的物品模板。返回越界下标时使用首帧。 */
    default int itemFrame(Player player,String item,int frames) { return 0; }
    default void menuEvent(Player player,String menu,String event,int page) {}
    /** Synchronous, nonblocking callbacks. Conditions must be read-only. Null means unknown. */
    default Boolean condition(Player player,String name,Object input) { return null; }
    default boolean action(Player player,String name,Object input) { return false; }
    record RankingEntry(String name,String value) {
        public RankingEntry {
            if (name.length()>96 || value.length()>96) throw new IllegalArgumentException("排行字段过长");
        }
    }
    /** Return an already sorted, viewer-authorized snapshot. No blocking I/O. */
    default List<RankingEntry> ranking(Player viewer,String source) { return List.of(); }
    default void tick() {}
    /** Read-only preflight before any live objects are changed. Throw to reject the entire publication. */
    default void validateReload(Set<String> changed) {}
    default void reload() {}
    default String diagnostics() { return ""; }
    @Override void close();
}
