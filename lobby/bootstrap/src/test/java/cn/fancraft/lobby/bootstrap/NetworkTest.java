package cn.fancraft.lobby.bootstrap;

import java.util.*;
import static cn.fancraft.protocol.Wire.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NetworkTest {
    @Test void placeholdersNeverInventMetrics() {
        Entry a=new Entry("a","A","games","stone","",Reach.ONLINE,Link.MISSING,Access.READY,
                4,10,"1","hello",4L,1,0,null);
        Entry b=new Entry("b","B","games","stone","",Reach.ONLINE,Link.AUTHENTICATED,Access.FULL,
                3,3,"1","hello",4L,1,1,new Sample(18.23,12.0,64,100,false,"fabric",3,3,256L));
        var d=new Directory(UUID.randomUUID(),9,List.of(a,b));
        assertEquals(9,Network.value(d,"network_online"));
        assertEquals(1,Network.value(d,"network_ready"));
        assertEquals(1,Network.value(d,"group_games_ready"));
        assertEquals(6,Network.value(d,"group_games_slots"));
        assertEquals(13,Network.value(d,"group_games_max"));
        assertEquals("fabric",Network.value(d,"server_b_platform"));
        assertEquals(256L,Network.value(d,"server_b_heaplimit"));
        assertNull(Network.value(d,"server_a_players"));
        assertEquals(7,Network.value(d,"group_games_online"));
        assertEquals(6,Network.value(d,"server_a_slots"));
        assertNull(Network.value(d,"server_a_tps"));
        assertNull(Network.value(d,"online:missing"));
        assertEquals(true,Network.value(d,"online:b"));
        assertEquals("18.2",Network.value(d,"server_b_tps"));
        assertEquals("已满员",Network.value(d,"server_b_status"));
        assertEquals("FULL",Network.value(d,"server_b_access"));
        assertEquals("READY",Network.value(d,"server_a_access"));
        assertNull(Network.value(d,"server_missing_access"));
    }
    @Test void groupRequestAndPrivacyBounds() {
        UUID player=UUID.randomUUID(),generation=UUID.randomUUID(),request=UUID.randomUUID();
        var group=new Request(generation,request,player,"games",100,true);
        assertEquals(group,request(encode(group).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var result=new Result(request,player,"games",Access.SUCCESS,"fabric");
        assertEquals(result,decode(encode(result),Result.class));
        var ignored=new HashSet<UUID>();
        for(int i=0;i<33;i++) ignored.add(UUID.randomUUID());
        assertThrows(IllegalArgumentException.class,()->new Privacy(generation,player,100,true,true,true,false,false,ignored));
    }
    @Test void permissionSnapshotsAreImmutableBoundedAndOptional() {
        UUID player=UUID.randomUUID(),generation=UUID.randomUUID();
        var grants=new HashSet<>(Set.of("vip"));
        var directory=new Directory(generation,1,List.of(),Map.of(player,grants));
        grants.clear();
        assertEquals(Set.of("vip"),decode(encode(directory),Directory.class).roles().get(player));
        var old=decode("{\"generation\":\""+generation+"\",\"online\":1,\"servers\":[]}",Directory.class);
        assertTrue(old.roles().isEmpty());
        assertThrows(IllegalArgumentException.class,()->new Directory(generation,1,List.of(),Map.of(player,Set.of("*"))));
        assertThrows(IllegalArgumentException.class,()->new Directory(generation,1,List.of(),
                Map.of(player,Set.of("a","b","c","d","e","f","g","h","i"))));
    }
}
