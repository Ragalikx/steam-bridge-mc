package steambridge.core;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** reads valve's networking debug output and turns the important bits into session log events */
public final class SteamP2PLog {
    private static final Pattern LOCK_HELD = Pattern.compile("lock held for ([0-9.]+)ms");
    private static final Pattern SELECTED =
            Pattern.compile("steamid:(\\d+).*Selected '(\\w+)' transport \\(ping=(\\d+)");
    private static final Pattern SUMMARY_CONN = Pattern.compile("\\[#(\\d+) .*steamid:(\\d+)");
    private static final Pattern ICE_FAIL = Pattern.compile("ice \\{[^}]*failure_reason_code: (\\d+)");
    private static final Pattern ICE_PING = Pattern.compile("ice \\{[^}]*initial_ping: (\\d+)");
    private static final Pattern ICE_SELECTED = Pattern.compile("ice \\{[^}]*selected_seconds: (\\d+)");
    private static final Pattern SDR_PING = Pattern.compile("sdr \\{[^}]*initial_ping: (\\d+)");
    private static final Pattern VPN_ADDRESS =
            Pattern.compile(
                    "\\b(100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\.\\d+\\.\\d+|fd7a:115c:a1e0:[0-9a-f:]*)");

    private static final long THROTTLE_MS = 60_000;
    private static final Map<String, Long> lastByKind = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> summarized = new ConcurrentHashMap<>();
    private static volatile LongFunction<String> names = id -> "steamid:" + id;
    private static volatile String transportMode = "AUTO";

    public static void setTransportMode(Enum<?> mode) {
        transportMode = mode != null ? mode.name() : "AUTO";
    }

    private SteamP2PLog() {}

    public static void setNameResolver(LongFunction<String> resolver) {
        names = resolver != null ? resolver : id -> "steamid:" + id;
    }

    /** chatty lines that only matter when digging through debug.log */
    public static boolean isNoise(String line) {
        return line.startsWith("ICE: Sending a STUN binding response")
                || line.startsWith("ICE: Incoming binding request")
                || line.startsWith("Received StatsPNPRouterToClient")
                || line.contains("Received PNP routes ack")
                || line.startsWith("Communications with routing cluster")
                || line.startsWith("Port failure on")
                || line.startsWith("Ping failure to cluster");
    }

    private static boolean throttled(String kind, long now) {
        Long last = lastByKind.get(kind);
        if (last != null && now - last < THROTTLE_MS) return true;
        lastByKind.put(kind, now);
        return false;
    }

    private static String name(String steamId) {
        try {
            return names.apply(Long.parseLong(steamId));
        } catch (RuntimeException failure) {
            return "steamid:" + steamId;
        }
    }

    public static void accept(String line) {
        accept(line, System.currentTimeMillis());
    }

    public static void accept(String line, long now) {
        if (line == null || line.isEmpty()) return;

        Matcher lock = LOCK_HELD.matcher(line);
        if (lock.find()) {
            double ms = Double.parseDouble(lock.group(1));
            if (line.contains("STUNRequest::Think")) {
                if (!throttled("stun", now))
                    SessionLog.add(SessionLog.Level.ERROR, "steambridge.log.stun_stall", Math.round(ms));
            } else if (ms >= 50 && !throttled("lock", now)) {
                SessionLog.add(SessionLog.Level.WARN, "steambridge.log.steam_busy", Math.round(ms));
            }
            return;
        }

        Matcher selected = SELECTED.matcher(line);
        if (selected.find()) {
            boolean relay = selected.group(2).equalsIgnoreCase("SDR");
            if (relay && transportMode.equals("P2P_ONLY")) {
                // p2p only is a preference, steam still falls back when no direct path exists
                SessionLog.add(
                        SessionLog.Level.ERROR,
                        "steambridge.log.p2p_only_fallback",
                        name(selected.group(1)),
                        selected.group(3));
                return;
            }
            SessionLog.add(
                    relay ? SessionLog.Level.WARN : SessionLog.Level.GOOD,
                    relay ? "steambridge.log.chose_relay" : "steambridge.log.chose_direct",
                    name(selected.group(1)),
                    selected.group(3));
            return;
        }

        if (line.contains("routing summary") && line.contains("ice {")) {
            Matcher conn = SUMMARY_CONN.matcher(line);
            if (!conn.find() || summarized.putIfAbsent(conn.group(1), Boolean.TRUE) != null) return;
            if (summarized.size() > 256) summarized.clear();
            String who = name(conn.group(2));
            Matcher fail = ICE_FAIL.matcher(line);
            int code = fail.find() ? Integer.parseInt(fail.group(1)) : 0;
            if (code != 0) {
                // summaries come when the connection closes: a result, not a live failure
                SessionLog.add(SessionLog.Level.WARN, "steambridge.log.ice_failed", who, code);
                return;
            }
            Matcher icePing = ICE_PING.matcher(line);
            Matcher sdrPing = SDR_PING.matcher(line);
            Matcher iceUsed = ICE_SELECTED.matcher(line);
            if (icePing.find() && sdrPing.find() && iceUsed.find() && iceUsed.group(1).equals("0")) {
                SessionLog.add(
                        SessionLog.Level.INFO,
                        "steambridge.log.relay_faster",
                        who,
                        icePing.group(1),
                        sdrPing.group(1));
            }
            return;
        }

        String lower = line.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("nat traversal") || lower.contains("5009")) {
            if (!throttled("nat", now))
                SessionLog.add(SessionLog.Level.ERROR, "steambridge.log.nat_failed");
            return;
        }

        Matcher vpn = VPN_ADDRESS.matcher(line);
        if (vpn.find()
                && (lower.contains("fail") || lower.contains("error") || lower.contains("timed out"))
                && !throttled("vpn:" + vpn.group(1), now)) {
            SessionLog.add(SessionLog.Level.WARN, "steambridge.log.vpn_failing", vpn.group(1));
        }
    }
}
