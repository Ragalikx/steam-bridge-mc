package steambridge.dedicated;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class VoicePortTest {
    @Test
    public void simpleVoiceChat() {
        assertEquals(24454, VoicePort.svcPort("# comment\nport=24454\nbind_address=\n", 25565));
        assertEquals(25000, VoicePort.svcPort("port = 25000\n", 25565));
        assertEquals(25565, VoicePort.svcPort("port=-1\n", 25565));
        assertEquals(24454, VoicePort.svcPort("max_voice_distance=48\n", 25565));
    }

    @Test
    public void plasmoVoice() {
        String config = "[voice]\nport = 1\n\n[host]\nip = \"0.0.0.0\"\nport = 0\n\n[host.public]\nport = 5\n";
        assertEquals(25565, VoicePort.plasmoPort(config, 25565));
        assertEquals(30000, VoicePort.plasmoPort("[host]\nport = 30000\n", 25565));
        assertEquals(25565, VoicePort.plasmoPort("[other]\nport = 9\n", 25565));
    }
}
