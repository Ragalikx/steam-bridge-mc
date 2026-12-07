package steambridge.core;

import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.util.concurrent.ConcurrentHashMap;

/** which local network interface the os would use to reach an address, cached briefly */
public final class LocalRoute {
    private static final long TTL_MS = 30_000;
    private static final ConcurrentHashMap<String, Entry> CACHE = new ConcurrentHashMap<>();

    private static final class Entry {
        final String name;
        final long at;

        Entry(String name, long at) {
            this.name = name;
            this.at = at;
        }
    }

    private LocalRoute() {}

    /** "eth0 192.168.1.23" style label, "" when unknown. remote is host or [v6] with optional :port */
    public static String interfaceFor(String remote) {
        String host = hostOf(remote);
        if (host.isEmpty()) return "";
        long now = System.currentTimeMillis();
        Entry cached = CACHE.get(host);
        if (cached != null && now - cached.at < TTL_MS) return cached.name;
        String name = lookup(host);
        if (CACHE.size() > 64) CACHE.clear();
        CACHE.put(host, new Entry(name, now));
        return name;
    }

    /** true for vpn style addresses (tailscale/cgnat 100.64.0.0/10, zerotier, wireguard names) */
    public static boolean looksLikeVpn(String label) {
        if (label == null) return false;
        String lower = label.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("tailscale")
                || lower.startsWith("wg")
                || lower.startsWith("zt")
                || lower.startsWith("tun")
                || lower.contains("vpn")) return true;
        for (String part : lower.split(" ")) {
            String[] octets = part.split("\\.");
            if (octets.length == 4) {
                try {
                    int a = Integer.parseInt(octets[0]), b = Integer.parseInt(octets[1]);
                    if (a == 100 && b >= 64 && b <= 127) return true;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return false;
    }

    static String hostOf(String remote) {
        if (remote == null) return "";
        String value = remote.trim();
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            return end > 1 ? value.substring(1, end) : "";
        }
        int colon = value.indexOf(':');
        return colon >= 0 && value.indexOf(':', colon + 1) < 0 ? value.substring(0, colon) : value;
    }

    private static String lookup(String host) {
        try (DatagramSocket probe = new DatagramSocket()) {
            // udp connect sends nothing, it only asks the os routing table
            probe.connect(new InetSocketAddress(InetAddress.getByName(host), 9));
            InetAddress local = probe.getLocalAddress();
            if (local == null || local.isAnyLocalAddress()) return "";
            NetworkInterface nic = NetworkInterface.getByInetAddress(local);
            String ip = local.getHostAddress();
            return nic != null ? nic.getName() + " " + ip : ip;
        } catch (Exception failure) {
            return "";
        }
    }
}
