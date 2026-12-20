package cn.fancraft.lobby.engine;

import cn.fancraft.lobby.api.StoredValue;
import java.util.*;
import org.junit.jupiter.api.Test;
import static cn.fancraft.lobby.engine.InteractionService.*;
import static org.junit.jupiter.api.Assertions.*;

class StateTest {
    @Test void scopesTtlAndArithmetic() {
        var global=new HashMap<String,StoredValue>();
        var saved=new HashMap<String,StoredValue>();
        var vars=new Variables(global,saved,(key,value) -> {
            if (value==null) saved.remove(key); else saved.put(key,value);
        });
        var local=Variables.Key.parse("local.tmp");
        var player=Variables.Key.parse("player.visits");
        var session=Variables.Key.parse("session.clicks");
        var shared=Variables.Key.parse("global.event");
        var frame=vars.new Frame();
        frame.write(local,"set","one",0,100);
        frame.write(player,"add",2L,50,100);
        frame.write(player,"add",-1L,0,120);
        frame.write(session,"set",true,0,100);
        frame.write(shared,"set",List.of(1,"a",false),0,100);
        var chain=vars.new Frame();
        assertNull(chain.get(local,121));
        assertEquals(true,chain.get(session,121));
        var other=new Variables(global,saved,(k,v)->{}).new Frame();
        assertEquals(1L,other.get(player,149));
        assertNull(other.get(player,150));
        assertNull(other.get(session,121));
        assertEquals(List.of(1L,"a",false),other.get(shared,121));
        frame.write(player,"delete",null,0,130);
        assertTrue(saved.isEmpty());
        frame.write(local,"set",Long.MAX_VALUE,0,130);
        assertThrows(ArithmeticException.class,()->frame.write(local,"add",1L,0,130));
        assertThrows(IllegalArgumentException.class,()->frame.write(local,"add",1.0,0,130));
        assertThrows(IllegalArgumentException.class,()->Variables.Key.parse("system.online"));
        assertThrows(IllegalArgumentException.class,()->new StoredValue(Double.NaN,0));
    }

    @Test void closedMenuInvalidatesOldFrame() {
        var vars=new Variables(new HashMap<>(),Map.of(),(k,v)->{});
        vars.openMenu();
        var original=vars.new Frame();
        var key=Variables.Key.parse("menu.page");
        original.write(key,"set",2,0,0);
        vars.closeMenu();
        vars.openMenu();
        assertNull(original.get(key,0));
        assertThrows(IllegalStateException.class,()->original.write(key,"set",5,0,0));
        assertNull(vars.new Frame().get(key,0));
    }

    @Test void priorityAndDuplicateHand() {
        var service=new InteractionService();
        var events=new ArrayList<String>();
        service.register(Priority.HOTBAR,i -> {events.add("item"); return Result.HANDLED;});
        service.register(Priority.NPC,i -> {events.add("npc"); return Result.HANDLED;});
        var remove=service.register(Priority.GUI,i -> {events.add("menu"); return Result.HANDLED;});
        service.register(Priority.SECURITY,i -> i.target().equals("bad")?Result.DENY:Result.PASS);
        assertEquals(Result.DENY,service.route(new Input(1,"bad",false)));
        assertTrue(events.isEmpty());
        assertEquals(Result.HANDLED,service.route(new Input(2,"valid",false)));
        assertEquals(Result.DENY,service.route(new Input(2,"valid",true)));
        remove.run();
        assertEquals(Result.HANDLED,service.route(new Input(3,"valid",false)));
        assertEquals(List.of("menu","npc"),events);
    }

    @Test void mutationsPreserveExpiryAndFailedWritesKeepPreviousValue() {
        var saved=new HashMap<String,StoredValue>();
        var vars=new Variables(new HashMap<>(),Map.of(),(name,value)->{
            if (value!=null && value.value().equals(13L)) throw new IllegalStateException("queue full");
            saved.put(name,value);
        });
        var key=Variables.Key.parse("player.list");
        var frame=vars.new Frame();
        frame.write(key,"append","first",500,100);
        frame.write(key,"append",9L,0,200);
        frame.write(key,"discard","first",0,300);
        assertEquals(new StoredValue(List.of(9L),600),saved.get("list"));
        assertEquals(1L,frame.remaining(key,599));
        assertNull(frame.remaining(key,600));
        frame.write(key,"set",14L,0,700);
        assertThrows(IllegalStateException.class,()->frame.write(key,"subtract",1L,0,701));
        assertEquals(14L,frame.get(key,702));
        frame.write(key,"set",Collections.nCopies(32,"bounded"),0,703);
        assertThrows(IllegalArgumentException.class,()->frame.write(key,"append","too many",0,704));
        assertEquals(32,((List<?>)frame.get(key,705)).size());
    }
}
