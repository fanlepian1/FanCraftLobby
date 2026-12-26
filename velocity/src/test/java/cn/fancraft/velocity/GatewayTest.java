package cn.fancraft.velocity;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.net.BindException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class GatewayTest {
    private static Gateway gateway() {
        var config=new Catalog(0,"lobby",List.of(),60,Map.of(),Set.of(),Set.of(),List.of(),5,Map.of());
        return new Gateway(config,null,LoggerFactory.getLogger(GatewayTest.class));
    }

    @Test void startupBindFailureRetriesAfterDelayOnly() {
        var listener=gateway();
        assertFalse(listener.retryDue(System.nanoTime()));
        long before=System.nanoTime();
        listener.onError(null,new BindException());
        assertFalse(listener.retryDue(before+TimeUnit.SECONDS.toNanos(4)));
        assertTrue(listener.retryDue(System.nanoTime()+TimeUnit.SECONDS.toNanos(5)));
        if (System.getProperty("os.name").equals("Linux")) assertTrue(listener.isReuseAddr());
    }

    @Test void unrelatedErrorsAndRunningListenerAreNeverReplaced() {
        var listener=gateway();
        listener.onError(null,new IOException());
        assertFalse(listener.retryDue(System.nanoTime()+TimeUnit.MINUTES.toNanos(1)));
        listener.onStart();
        listener.onError(null,new BindException());
        assertFalse(listener.retryDue(System.nanoTime()+TimeUnit.MINUTES.toNanos(1)));
    }
}
