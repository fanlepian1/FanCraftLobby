package cn.fancraft.velocity;

import java.util.*;
import org.junit.jupiter.api.Test;
import static cn.fancraft.protocol.Wire.*;
import static org.junit.jupiter.api.Assertions.*;

class RoutingTest {
    private static final long TIME=90000;
    private static Node online(String id,int order,int players,int weight,int limit) {
        var n=new Node(new Node.Config(id,id,"games","stone","",order,true,"node."+id,"group.games",
                Node.Policy.REQUIRED,false),"bridge","test",new Routing.Options(weight,limit,Set.of(774),"allow"));
        var ping=new Node.Ping(15,50,"1.21.11","",2);
        n.ping(ping,TIME-5000); n.ping(ping,TIME);
        n.report(new Beat(1,TIME,false,new Sample(20.0,2.0,90,90,false,"paper",players,20,256L)));
        return n;
    }
    @Test void filtersBeforeRankingAndCountsOutstandingRequests() {
        var a=online("a",0,1,2,3);
        var b=online("b",1,5,1,0);
        assertEquals(Access.VERSION,Routing.check(a,TIME,1,0,763,k->true).access());
        assertEquals(Access.DENIED,Routing.check(a,TIME,1,0,774,k->!k.equals("group.games")).access());
        assertEquals(Access.FULL,Routing.check(a,TIME,2,1,774,k->true).access());
        assertEquals(Access.FULL,Routing.check(a,TIME,0,2,774,k->true).access());
        var choices=List.of(Routing.check(a,TIME,0,0,774,k->!k.equals("node.a")),
                Routing.check(b,TIME,0,0,774,k->true));
        for (var mode:Routing.Mode.values()) assertSame(b,Routing.choose(choices,mode).orElseThrow().node());
        assertEquals(20,b.view(TIME).max());
        assertEquals(5,b.view(TIME).online());
        assertEquals(3,a.view(TIME).max());
    }
    @Test void strategiesAndWhitelist() {
        var a=online("a",2,1,1,2);
        var b=online("b",1,7,1,20);
        var c=online("c",3,9,4,20);
        var list=List.of(a,b,c).stream().map(n->Routing.check(n,TIME,0,0,774,k->true)).toList();
        assertSame(a,Routing.choose(list,Routing.Mode.LEAST).orElseThrow().node());
        assertSame(b,Routing.choose(list,Routing.Mode.ORDERED).orElseThrow().node());
        assertSame(c,Routing.choose(list,Routing.Mode.BALANCED).orElseThrow().node());
        b.report(new Beat(2,TIME,false,new Sample(null,null,50,1,true)));
        assertEquals(Access.WHITELIST,Routing.check(b,TIME,0,0,774,k->!k.equals("allow")).access());
        assertEquals(Access.READY,Routing.check(b,TIME,0,0,774,k->true).access());
        assertEquals(Access.FULL,Routing.check(b,TIME,20,0,774,k->true).access());
        assertEquals(Access.PENDING,Routing.check(b,TIME+TTL+1,0,0,774,k->true).access());
    }
    @Test void staleAuthorizationDoesNotSurviveChangedCredentials() {
        var old=online("a",0,3,1,0);
        var n=new Node(old.config,"bridge","changed");
        n.inherit(old);
        assertEquals(Access.REQUIRED,n.view(TIME).access());
        assertNull(n.view(TIME).metrics());
        assertThrows(IllegalArgumentException.class,()->new Routing.Options(0,0,Set.of(),""));
        assertThrows(IllegalArgumentException.class,()->new Routing.Options(1,0,Set.of(-1),""));
    }
}
