package steambridge.steam;

import steambridge.core.SessionLog;
import steambridge.core.SteamP2PLog;

import static org.junit.Assert.*;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

public class SteamP2PLogTest {
    @Before
    public void reset() {
        SessionLog.clear();
        SteamP2PLog.setNameResolver(id -> "friend" + id);
    }

    private static String lastKey() {
        List<SessionLog.Entry> entries = SessionLog.snapshot();
        return entries.isEmpty() ? null : entries.get(entries.size() - 1).key;
    }

    @Test
    public void stunStallIsAnErrorAndThrottled() {
        String line =
                "SteamNetworkingSockets lock held for 27.8ms.  (Performance warning.) "
                        + " ServiceThread,CSteamNetworkingSocketsSTUNRequest::Think(x10000),SendUDPacket(x10000)";
        SteamP2PLog.accept(line, 1_000_000);
        SteamP2PLog.accept(line, 1_000_500);
        assertEquals(1, SessionLog.snapshot().size());
        assertEquals("steambridge.log.stun_stall", lastKey());
    }

    @Test
    public void transportChoiceAndIceSummary() {
        SteamP2PLog.accept(
                "[#1 PNP steamid:7 vport 0] Selected 'SDR' transport (ping=95, score=138+0)", 1);
        assertEquals("steambridge.log.chose_relay", lastKey());
        SteamP2PLog.accept(
                "[#42 P2P SDR steamid:7 vport 0] Sending NoConnection routing summary to x: { ice {"
                        + "   failure_reason_code: 4999 } sdr {   initial_ping: 95 }  }",
                2);
        assertEquals("steambridge.log.ice_failed", lastKey());
        SteamP2PLog.accept(
                "[#43 P2P SDR steamid:7 vport 0] Sending ConnectionClosed routing summary to x: { ice {"
                        + "   initial_ping: 205   failure_reason_code: 0   selected_seconds: 0 } sdr {"
                        + "   initial_ping: 97 }  }",
                3);
        assertEquals("steambridge.log.relay_faster", lastKey());
        assertEquals("friend7", SessionLog.snapshot().get(2).args[0]);
    }

    @Test
    public void abortedIceIsNotANatFailure() {
        SteamP2PLog.accept(
                "[#859780686 P2P steamid:76561199216496697 vport 1] Guessed ICE failure to be 3997:"
                        + " NAT traversal aborted",
                7_000_000);
        assertNull(lastKey());
        SteamP2PLog.accept("Connection to 162.254.195.5009 timed out", 8_000_000);
        assertNull(lastKey());
        SteamP2PLog.accept("[#1 P2P steamid:1 vport 0] Guessed ICE failure to be 5009: NAT", 9_000_000);
        assertEquals("steambridge.log.nat_failed", lastKey());
    }

    @Test
    public void noGuessingAndNoise() {
        SteamP2PLog.accept("STUN request to stun.l.google.com from 100.78.227.83 failed", 5);
        assertNull(lastKey());
        assertTrue(SteamP2PLog.isNoise("ICE: Sending a STUN binding response to 1.2.3.4:5 from 6.7.8.9:10."));
        assertFalse(SteamP2PLog.isNoise("Selected 'ICE' transport (ping=20)"));
    }

    @Test
    public void duplicatesCollapse() {
        SessionLog.add(SessionLog.Level.WARN, "steambridge.log.chose_relay", "who", "133");
        SessionLog.add(SessionLog.Level.WARN, "steambridge.log.chose_relay", "who", "179");
        assertEquals(1, SessionLog.snapshot().size());
        SessionLog.add(SessionLog.Level.GOOD, "steambridge.log.diag_saved");
        SessionLog.add(SessionLog.Level.GOOD, "steambridge.log.diag_saved");
        SessionLog.add(SessionLog.Level.GOOD, "steambridge.log.diag_saved");
        assertEquals(2, SessionLog.snapshot().size());
        assertEquals(3, SessionLog.snapshot().get(1).count);
    }

    @Test
    public void relayUnderP2POnlyIsAnError() {
        SteamP2PLog.setTransportMode(SteamServerBase.TransportMode.P2P_ONLY);
        SteamP2PLog.accept("[#9 PNP steamid:8 vport 0] Selected 'SDR' transport (ping=176, score=1)", 9);
        assertEquals("steambridge.log.p2p_only_fallback", lastKey());
        SteamP2PLog.setTransportMode(SteamServerBase.TransportMode.AUTO);
    }
}
