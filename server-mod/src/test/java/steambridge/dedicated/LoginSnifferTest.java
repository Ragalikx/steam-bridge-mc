package steambridge.dedicated;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;

public class LoginSnifferTest {
    private static void varInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    private static void string(ByteArrayOutputStream out, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        varInt(out, bytes.length);
        out.write(bytes, 0, bytes.length);
    }

    private static void frame(ByteArrayOutputStream out, byte[] body) {
        varInt(out, body.length);
        out.write(body, 0, body.length);
    }

    private static byte[] login(int nextState, String name, boolean uuid) {
        ByteArrayOutputStream hello = new ByteArrayOutputStream();
        varInt(hello, 0);
        varInt(hello, 767);
        string(hello, "127.0.0.1\0FML3\0");
        hello.write(0x63);
        hello.write(0xDD);
        varInt(hello, nextState);
        ByteArrayOutputStream start = new ByteArrayOutputStream();
        varInt(start, 0);
        string(start, name);
        if (uuid) start.write(new byte[16], 0, 16);
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        frame(all, hello.toByteArray());
        frame(all, start.toByteArray());
        return all.toByteArray();
    }

    @Test
    public void readsNameOldAndNewLoginStart() {
        assertEquals("Ragalikx", LoginSniffer.parse(login(2, "Ragalikx", false)));
        assertEquals("Steve_99", LoginSniffer.parse(login(2, "Steve_99", true)));
    }

    @Test
    public void waitsForMoreBytes() {
        byte[] full = login(2, "Ragalikx", true);
        for (int cut = 0; cut < full.length - 17; cut++)
            assertNull(LoginSniffer.parse(Arrays.copyOf(full, cut)));
    }

    @Test
    public void ignoresStatusPingAndJunk() {
        assertNull(LoginSniffer.parse(login(1, "Ragalikx", false)));
        assertNull(LoginSniffer.parse(new byte[] {(byte) 0xFE, 0x01, (byte) 0xFA}));
        assertNull(LoginSniffer.parse(login(2, "ThisNameIsWayTooLongForMinecraft", false)));
    }
}
