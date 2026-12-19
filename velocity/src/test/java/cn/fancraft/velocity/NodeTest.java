package cn.fancraft.velocity;

import static cn.fancraft.protocol.Wire.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class NodeTest {
    private static final long NOW=123456;
    private static final Node.Ping OK=new Node.Ping(2,20,"1.21.11","hello",6);
    private static final Sample SAMPLE=new Sample(20.0,1.5,100,777,false);
    private static Node node(Node.Policy policy) {
        return new Node(new Node.Config("s","s","a","stone","",0,true,"","",policy,false),"bridge",null);
    }
    private static Node online(Node.Policy policy) {
        var n=node(policy);
        n.ping(OK,NOW-5000);
        n.ping(OK,NOW);
        return n;
    }
    @Test void debounceBothDirectionsAndExpire() {
        var n=online(Node.Policy.AUTO);
        n.ping(null,NOW+1);
        assertEquals(Reach.ONLINE,n.view(NOW+1).reach());
        n.ping(null,NOW+2);
        assertEquals(Access.OFFLINE,n.view(NOW+2).access());
        n.ping(OK,NOW+3);
        assertNotEquals(Access.READY,n.view(NOW+3).access());
        n.ping(OK,NOW+4);
        assertEquals(Access.READY,n.view(NOW+4).access());
        assertEquals(Reach.UNKNOWN,n.view(NOW+5+TTL).reach());
    }
    @Test void requiredAndAutoKeepBasicDataSeparate() {
        for (var policy:Node.Policy.values()) {
            var n=online(policy);
            var unavailable=policy==Node.Policy.REQUIRED?Access.REQUIRED:Access.READY;
            assertEquals(unavailable,n.view(NOW).access());
            n.report(new Beat(1,NOW-1,false,SAMPLE));
            assertEquals(Access.READY,n.view(NOW).access());
            assertEquals(policy==Node.Policy.DISABLED?null:SAMPLE,n.view(NOW).metrics());
            var stale=n.view(NOW+TTL);
            assertEquals(unavailable,stale.access());
            assertNull(stale.metrics());
            assertEquals(18,stale.slots());
            n.disconnect(Link.INCOMPATIBLE);
            assertEquals(unavailable,n.view(NOW).access());
        }
    }
    @Test void fullMaintenanceAndWhitelist() {
        var n=online(Node.Policy.AUTO);
        n.report(new Beat(1,NOW,true,SAMPLE));
        assertEquals(Access.MAINTENANCE,n.view(NOW).access());
        n.report(new Beat(2,NOW,false,new Sample(null,null,34,45,true)));
        assertEquals(Access.WHITELIST,n.view(NOW).access());
        n.disconnect(Link.MISSING);
        n.ping(new Node.Ping(21,20,"","",0),NOW);
        assertEquals(0,n.view(NOW).slots());
        assertEquals(Access.FULL,n.view(NOW).access());
    }
}
