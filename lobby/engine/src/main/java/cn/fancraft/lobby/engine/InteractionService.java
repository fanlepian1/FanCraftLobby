package cn.fancraft.lobby.engine;

import java.util.*;
import java.util.function.Function;

/** 每个连接独有。输入序号由平台给出，同一次点击的主副手与复合事件共用序号。 */
public final class InteractionService {
    public enum Result { PASS, HANDLED, DENY }
    public enum Priority { SECURITY, GUI, TOOL, NPC, BLOCK, HOTBAR, SEAT, REGION, DEFAULT }
    public record Input(long sequence,String target,boolean offhand) {}
    private final EnumMap<Priority,List<Function<Input,Result>>> handlers=new EnumMap<>(Priority.class);
    private long consumed=Long.MIN_VALUE;

    public Runnable register(Priority priority,Function<Input,Result> action) {
        var bucket=handlers.computeIfAbsent(priority,k -> new ArrayList<>());
        bucket.add(action);
        return () -> bucket.remove(action);
    }

    public Result route(Input input) {
        if (input.sequence()<=consumed) return Result.DENY;
        for (var bucket:handlers.values()) {
            for (var handler:List.copyOf(bucket)) {
                var result=Objects.requireNonNull(handler.apply(input));
                if (result!=Result.PASS) {
                    consumed=input.sequence();
                    return result;
                }
            }
        }
        return Result.PASS;
    }
}
