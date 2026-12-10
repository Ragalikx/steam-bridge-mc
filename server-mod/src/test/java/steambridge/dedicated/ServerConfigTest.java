package steambridge.dedicated;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;
import steambridge.steam.SteamServerBase.AccessPolicy;
import steambridge.steam.SteamServerBase.TransportMode;

public class ServerConfigTest {
    private static ServerConfig load(String text) throws Exception {
        Path dir = Files.createTempDirectory("sbm-config");
        Path file = dir.resolve("steambridge-server.properties");
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
        return ServerConfig.load(file);
    }

    @Test
    public void ignoresCase() throws Exception {
        ServerConfig config =
                load("ROUTE= Auto \n  Access =  FRIENDS\nIce=False\nVirtualPort : 4\nvoiceport = 25000\n");
        assertEquals(TransportMode.AUTO, config.route);
        assertEquals(AccessPolicy.FRIENDS_ONLY, config.access);
        assertFalse(config.ice);
        assertEquals(4, config.virtualPort);
        assertEquals(25000, config.voicePort);
        assertTrue(config.problems.toString(), config.problems.isEmpty());
    }

    @Test
    public void routeWords() throws Exception {
        assertEquals(TransportMode.P2P_ONLY, load("route=P2P").route);
        assertEquals(TransportMode.RELAY_ONLY, load("route=  RELAY").route);
    }

    @Test
    public void onlyExactWords() throws Exception {
        ServerConfig config =
                load("virtual port = 4\naccess = friends only\nice = off\nroute = direct\n");
        assertEquals(0, config.virtualPort);
        assertEquals(AccessPolicy.EVERYONE, config.access);
        assertTrue(config.ice);
        assertEquals(TransportMode.AUTO, config.route);
        assertEquals(config.problems.toString(), 4, config.problems.size());
    }

    @Test
    public void badValuesFallBackWithAWarning() throws Exception {
        ServerConfig config = load("route=fast\ntimeoutConnect=999\nice=maybe\nwhat=ever\n");
        assertEquals(TransportMode.AUTO, config.route);
        assertEquals(30, config.timeoutConnect);
        assertTrue(config.ice);
        assertEquals(config.problems.toString(), 4, config.problems.size());
    }

    @Test
    public void stunListIsCleanedUp() throws Exception {
        assertEquals(
                "stun:stun.cloudflare.com:3478,stun:stun.l.google.com:19302",
                load("stunServers = stun.cloudflare.com:3478 ,  STUN:stun.l.google.com:19302").stunServers
                        .replace("STUN:", "stun:"));
    }

    @Test
    public void missingFileIsWrittenAndReadsBack() throws Exception {
        Path dir = Files.createTempDirectory("sbm-config");
        Path file = dir.resolve("config/steambridge-server.properties");
        ServerConfig first = ServerConfig.load(file);
        assertTrue(Files.exists(file));
        ServerConfig again = ServerConfig.load(file);
        assertTrue(again.problems.toString(), again.problems.isEmpty());
        assertEquals(first.route, again.route);
        assertEquals(first.stunServers, again.stunServers);
        assertTrue(new String(Files.readAllBytes(file), StandardCharsets.UTF_8).contains("route = auto"));
    }

    @Test
    public void oldTwoKeyFileGetsTheRestAdded() throws Exception {
        Path dir = Files.createTempDirectory("sbm-config");
        Path file = dir.resolve("steambridge-server.properties");
        Files.write(file, "access=friends\nroute=relay\n".getBytes(StandardCharsets.UTF_8));
        ServerConfig.load(file);
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertTrue(text.contains("access = friends"));
        assertTrue(text.contains("route = relay"));
        assertTrue(text.contains("timeoutConnected = 60"));
    }
}
