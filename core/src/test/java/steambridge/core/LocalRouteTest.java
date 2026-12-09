package steambridge.core;

import static org.junit.Assert.*;

import org.junit.Test;

public class LocalRouteTest {
    @Test
    public void parsesHosts() {
        assertEquals("1.2.3.4", LocalRoute.hostOf("1.2.3.4:27015"));
        assertEquals("::1", LocalRoute.hostOf("[::1]:5"));
        assertEquals("", LocalRoute.hostOf(""));
    }

    @Test
    public void loopbackResolvesToSomeInterface() {
        assertTrue(LocalRoute.interfaceFor("127.0.0.1").contains("127.0.0.1"));
    }
}
