package fixture;

import cn.fancraft.lobby.api.FCLExtension;
import java.nio.file.*;
import java.io.*;

public final class Probe implements FCLExtension {
    private Context context;
    @Override public void enable(Context c) {
        context=c;
        c.own(()->System.out.println("RELEASE "+c.name()));
        switch (c.name()) {
            case "BaseProbe" -> {
                c.publish("echo",String::toUpperCase);
                c.command("tripprobe",null,(p,s)->{ throw new IllegalStateException("fixture-private-value"); });
                c.every(1,()->System.out.println("HEARTBEAT BaseProbe"));
            }
            case "Dependent" -> {
                if (!c.query("BaseProbe","echo","ping").orElseThrow().equals("PING")) throw new AssertionError();
                System.out.println("SERVICE OK");
                c.command("restrictedprobe","fcl.probe",(p,s)->System.out.println("PERMITTED"));
            }
            case "Broken" -> {
                c.command("rollbackprobe",null,(p,s)->{});
                throw new IllegalStateException("fixture-private-value");
            }
            case "Healthy" -> {
                c.command("rollbackprobe",null,(p,s)->System.out.println("HEALTHY"));
                c.every(1,()->System.out.println("HEARTBEAT Healthy"));
            }
            default -> System.out.println("UNEXPECTED "+c.name());
        }
    }
    @Override public void close() {
        if (context!=null) System.out.println("CLOSE "+context.name());
    }
}
