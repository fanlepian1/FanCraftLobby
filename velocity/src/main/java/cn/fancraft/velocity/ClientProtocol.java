package cn.fancraft.velocity;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.UUID;
import org.slf4j.Logger;

/** Velocity can expose a translated protocol when ViaVersion handles newer clients. */
@FunctionalInterface
interface ClientProtocol {
    int read(Player player);

    static ClientProtocol detect(ProxyServer proxy,Logger log) {
        var plugin=proxy.getPluginManager().getPlugin("viaversion");
        if (plugin.isEmpty()) return player->player.getProtocolVersion().getProtocol();
        try {
            var loader=plugin.get().getInstance().orElseThrow().getClass().getClassLoader();
            var via=loader.loadClass("com.viaversion.viaversion.api.Via");
            var api=via.getMethod("getAPI").invoke(null);
            var method=via.getMethod("getAPI").getReturnType().getMethod("getPlayerVersion",UUID.class);
            return player->{
                try { return (int)method.invoke(api,player.getUniqueId()); }
                catch (ReflectiveOperationException | RuntimeException unavailable) { return -1; }
            };
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            log.warn("ViaVersion API unavailable, protocol-restricted destinations will be refused");
            return player->-1;
        }
    }
}
