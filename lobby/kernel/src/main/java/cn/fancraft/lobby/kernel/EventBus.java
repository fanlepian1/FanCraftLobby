package cn.fancraft.lobby.kernel;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** 在发布线程同步分发精确类型。订阅数量小，发布不复制列表。 */
public final class EventBus {
    private record Handler(Class<?> type, Consumer<Object> action) {}
    private final CopyOnWriteArrayList<Handler> handlers = new CopyOnWriteArrayList<>();

    public <T> void listen(ResourceScope scope, Class<T> type, Consumer<T> action) {
        var handler = new Handler(type, event -> {
            if (scope.active()) action.accept(type.cast(event));
        });
        handlers.add(handler);
        scope.own("event", () -> handlers.remove(handler));
    }

    public void publish(Object event) {
        for (var handler : handlers) {
            if (handler.type() == event.getClass()) handler.action().accept(event);
        }
    }

    public int size() { return handlers.size(); }
}
