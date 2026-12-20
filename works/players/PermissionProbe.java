package fixture;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.permission.PermissionsSetupEvent;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.Player;
import java.nio.file.*;

/** Isolated test proxy only. */
public final class PermissionProbe {
    @Subscribe public void setup(PermissionsSetupEvent event) {
        if (!(event.getSubject() instanceof Player p) || !p.getUsername().equals("FclProbe0")) return;
        var original=event.getProvider();
        event.setProvider(subject->{
            var fallback=original.createFunction(subject);
            return key->key.equals("fcl.group.probe")?
                    (Files.exists(Path.of("grant-probe"))?Tristate.TRUE:Tristate.FALSE):fallback.getPermissionValue(key);
        });
    }
}
