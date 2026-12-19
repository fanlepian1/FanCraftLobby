package example;

import cn.fancraft.lobby.api.FCLExtension;
import net.minestom.server.entity.Player;
import java.util.Map;

/** Trusted example for FCL API 0.7. All callbacks run on the host. */
public final class Greeter implements FCLExtension {
    private long elapsed;
    private String greeting;
    @Override public void load(Map<String,Object> config) {
        if (!(config.get("greeting") instanceof String value) || value.isBlank() || value.length()>80)
            throw new IllegalArgumentException("greeting");
        greeting=value;
    }
    @Override public void enable(Context context) {
        context.every(1,()->elapsed++);
        context.command("greetme","example.greet",(player,arg)->
                player.sendMessage(greeting+" "+player.getUsername()));
        context.publish("uptime",ignored->Long.toString(elapsed));
    }
    @Override public Object placeholder(Player player,String key) {
        return key.equals("ext_greeter_seconds")?elapsed:null;
    }
    @Override public void close() {
        // Registered commands, services and jobs are released by the host.
    }
}
