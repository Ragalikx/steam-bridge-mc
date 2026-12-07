package steambridge.core;

import static org.junit.Assert.*;

import org.junit.Test;

public class LocalRouteTest {
    @Test
    public void parsesHostsAndSpotsVpn() {
        assertEquals("1.2.3.4", LocalRoute.hostOf("1.2.3.4:27015"));
        assertEquals("::1", LocalRoute.hostOf("[::1]:5"));
        assertEquals("", LocalRoute.hostOf(""));
        assertTrue(LocalRoute.looksLikeVpn("tailscale0 100.101.5.2"));
        assertTrue(LocalRoute.looksLikeVpn("enp3s0 100.84.1.1"));
        assertFalse(LocalRoute.looksLikeVpn("eth0 192.168.1.23"));
    }

    @Test
    public void loopbackResolvesToSomeInterface() {
        assertTrue(LocalRoute.interfaceFor("127.0.0.1").contains("127.0.0.1"));
    }
}
