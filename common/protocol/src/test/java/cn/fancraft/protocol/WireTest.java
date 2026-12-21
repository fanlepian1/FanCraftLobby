package cn.fancraft.protocol;

import java.util.UUID;
import static cn.fancraft.protocol.Wire.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;

class WireTest {
    @Test void restrictEndpoints() {
        assertThrows(IllegalArgumentException.class,()->Control.endpoint("ws://example.com:9000"));
        assertThrows(IllegalArgumentException.class,()->Control.endpoint("ws://127.0.0.1:9000?token=unsafe"));
        assertThrows(IllegalArgumentException.class,()->Control.endpoint("wss://example.com:65536/control"));
        var bad=assertThrows(IllegalArgumentException.class,()->Control.endpoint("wss://bad host/private_value"));
        assertFalse(bad.getMessage().contains("private_value"));
        assertEquals("wss",Control.endpoint("wss://example.com/control").getScheme());
        assertEquals("ws",Control.endpoint("ws://127.0.0.1:25580").getScheme());
    }
    @Test void boundRequests() {
        var id=UUID.randomUUID();
        var req=new Request(id,id,id,"survival",1234);
        assertEquals(req,request(encode(req).getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class,()->new Request(id,id,id,"localhost:25565",1234));
        assertThrows(IllegalArgumentException.class,()->request(new byte[513]));
        assertThrows(RuntimeException.class,()->request("{}".getBytes(StandardCharsets.UTF_8)));
        assertFalse(fresh(10000,16000,5000));
        assertFalse(fresh(19000,16000,5000));
    }
}
