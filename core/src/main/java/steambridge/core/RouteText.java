package steambridge.core;

import java.net.InetAddress;
import java.util.Arrays;

/** steam route bits as text: SteamNetworkingIPAddr and SteamNetworkingPOPID */
public final class RouteText {
    private RouteText() {}

    /** 16 byte ipv6 (ipv4 mapped for v4) plus port, "" when unset */
    public static String address(byte[] ip, int port) {
        if (ip == null || ip.length != 16) return "";
        boolean empty = true;
        for (byte b : ip) if (b != 0) empty = false;
        if (empty) return "";
        boolean mapped = ip[10] == (byte) 0xFF && ip[11] == (byte) 0xFF;
        for (int i = 0; i < 10 && mapped; i++) if (ip[i] != 0) mapped = false;
        try {
            String host =
                    InetAddress.getByAddress(mapped ? Arrays.copyOfRange(ip, 12, 16) : ip)
                            .getHostAddress();
            String shown = mapped ? host : "[" + host + "]";
            return port != 0 ? shown + ":" + port : shown;
        } catch (java.net.UnknownHostException impossible) {
            return "";
        }
    }

    /** packs up to 4 ascii chars, e.g. fra or sto2 */
    public static String popName(int id) {
        if (id == 0) return "";
        StringBuilder name = new StringBuilder();
        for (int shift = 24; shift >= 0; shift -= 8) {
            int c = (id >>> shift) & 0xFF;
            if (c >= 0x20 && c < 0x7F) name.append((char) c);
        }
        return name.toString();
    }
}
