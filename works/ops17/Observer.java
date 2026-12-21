package fixture;

import cn.fancraft.lobby.api.FCLExtension;
import java.util.Set;

public final class Observer implements FCLExtension {
    private Context context;
    @Override public void enable(Context c) {
        context=c;
        if (!c.services("WelcomeStats").contains("joins") || !c.services("notDeclared").isEmpty()) throw new AssertionError();
        c.listen(EventType.JOIN,e->System.out.println("JOIN count="+c.query("WelcomeStats","joins","").orElseThrow()));
        c.listen(EventType.RELOADED,e->System.out.println("PUBLISHED "+e.changes()));
        c.listen(EventType.READY,e->System.out.println("OBSERVER READY"));
        c.listen(EventType.STOPPING,e->System.out.println("OBSERVER STOPPING"));
        c.listen(EventType.JOIN,e->System.out.println("UNEXPECTED LISTENER")).close();
    }
    @Override public void validateReload(Set<String> changed) {
        if (changed.contains("chat")) throw new IllegalArgumentException("private-test-value");
    }
    @Override public void close() { System.out.println("OBSERVER CLOSE"); }
}
