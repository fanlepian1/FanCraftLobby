package cn.fancraft.lobby.api;

import java.util.UUID;

/** 玩家权限提供者。实时调用必须只读本地快照，无法确认时拒绝。 */
@FunctionalInterface
public interface PermissionProvider {
    boolean allowed(UUID player, String node);
}
