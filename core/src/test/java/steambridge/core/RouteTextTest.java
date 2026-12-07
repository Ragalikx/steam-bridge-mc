package steambridge.core;

import static org.junit.Assert.*;

import org.junit.Test;

public class RouteTextTest {
    @Test
    public void formatsMappedV4AndPop() {
        byte[] ip = new byte[16];
        ip[10] = (byte) 0xFF;
        ip[11] = (byte) 0xFF;
        ip[12] = (byte) 194;
        ip[13] = 44;
        ip[14] = 8;
        ip[15] = (byte) 206;
        assertEquals("194.44.8.206:62251", RouteText.address(ip, 62251));
        assertEquals("", RouteText.address(new byte[16], 5));
        assertEquals("fra", RouteText.popName(('f' << 16) | ('r' << 8) | 'a'));
        assertEquals("", RouteText.popName(0));
    }
}
