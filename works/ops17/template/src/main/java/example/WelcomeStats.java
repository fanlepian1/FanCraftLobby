package example;

import cn.fancraft.lobby.api.FCLExtension;
import java.util.Map;

/** Server lifetime counter. No database or independent scheduler is needed. */
public final class WelcomeStats implements FCLExtension {
    private String label;
    private long joins;
    private Registration listener;

    @Override public void load(Map<String,Object> config) {
        if (!(config.get("message") instanceof String s) || s.isBlank() || s.length()>64)
            throw new IllegalArgumentException("message");
        label=s;
    }
    @Override public void enable(Context context) {
        listener=context.listen(EventType.JOIN,event->joins++);
        context.publish("joins",ignored->Long.toString(joins));
        context.command("welcomestats","example.stats",(player,input)->{
            player.sendMessage(label+" "+joins);
            if (context.services("Greeter").contains("uptime"))
                context.query("Greeter","uptime","").ifPresent(value->player.sendMessage("Greeter "+value+" s"));
        });
    }
    @Override public void close() {
        if (listener!=null) listener.close();
    }
}
