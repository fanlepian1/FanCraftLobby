package cn.fancraft.paper;

import cn.fancraft.protocol.Probe;
import org.bukkit.plugin.java.JavaPlugin;

public final class PaperBridge extends JavaPlugin {
    private Probe probe;
    @Override public void onEnable() {
        probe=new Probe(getDataFolder().toPath());
        getServer().getScheduler().runTaskTimer(this,() -> {
            var server=getServer();
            probe.record(server.getTPS()[0],server.getAverageTickTime(),server.hasWhitelist(),
                    "paper",server.getOnlinePlayers().size(),server.getMaxPlayers());
        },1,20);
    }
    @Override public void onDisable() { if (probe!=null) probe.close(); }
}
