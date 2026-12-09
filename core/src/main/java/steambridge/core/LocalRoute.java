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
