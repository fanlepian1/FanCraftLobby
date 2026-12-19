package cn.fancraft.lobby.api;

import java.util.Set;

/** 内置模块声明。required 决定启停约束，optional 只影响启动顺序和降级显示。 */
public record ModuleSpec(String id, Set<String> required, Set<String> optional, boolean essential) {
    public ModuleSpec {
        if (!id.matches("[a-z][a-z0-9-]{0,47}")) throw new IllegalArgumentException("非法模块 ID: " + id);
        required = Set.copyOf(required);
        optional = Set.copyOf(optional);
    }
}
