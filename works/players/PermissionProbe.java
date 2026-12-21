package fixture;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.permission.PermissionsSetupEvent;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.Player;
import java.nio.file.*;

/** Isolated test proxy only. */
public final class PermissionProbe {
    @Subscribe public void setup(PermissionsSetupEvent event) {
        if (!(event.getSubject() instanceof Player p) || !p.getUsername().matches("FclProbe[01]")) return;
        var original=event.getProvider();
        event.setProvider(subject->{
            var fallback=original.createFunction(subject);
            return key->(key.equals("fcl.chat.global") || key.equals("fcl.chat.private")
                    || key.equals("fcl.chat.announce") && p.getUsername().equals("FclProbe0"))?Tristate.TRUE:
                    key.equals("fcl.group.probe") && p.getUsername().equals("FclProbe0")?
                    (Files.exists(Path.of("grant-probe"))?Tristate.TRUE:Tristate.FALSE):fallback.getPermissionValue(key);
        });
    }
}
