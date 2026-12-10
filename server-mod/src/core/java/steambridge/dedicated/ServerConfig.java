/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.dedicated;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import steambridge.core.JsonSettings;
import steambridge.steam.SteamServerBase.AccessPolicy;
import steambridge.steam.SteamServerBase.TransportMode;

/**
 * config/steambridge-server.properties. The server jar does not need the client config: every
 * setting lives here. Keys and values are exact words but ignore case ("Route = Auto" works,
 * "virtual port" does not), a bad value logs a warning and falls back to the default.
 */
final class ServerConfig {
    private static final JsonSettings BASE = JsonSettings.defaults();

    AccessPolicy access = AccessPolicy.EVERYONE;
    TransportMode route = TransportMode.AUTO;
    boolean ice = true;
    boolean allowWithoutAuth = BASE.allowWithoutAuth;
    boolean voice = true;
    int voicePort; // 0 = auto
    int virtualPort = BASE.virtualPort;
    int timeoutConnect = BASE.timeoutInitialSec;
    int timeoutConnected = BASE.timeoutConnectedSec;
    String stunServers = BASE.stunServers;
    String minecraftAddress = ""; // empty = auto
    int minecraftPort; // 0 = auto
    boolean steamLog = true;

    final List<String> problems = new ArrayList<>();

    JsonSettings toSettings() {
        return new JsonSettings(
                allowWithoutAuth,
                virtualPort,
                voice,
                false,
                "allow",
                timeoutConnect,
                timeoutConnected,
                stunServers,
                ice);
    }

    // ---------------------------------------------------------------- reading

    static ServerConfig load(Path file) {
        ServerConfig config = new ServerConfig();
        Map<String, String> raw = new LinkedHashMap<>();
        boolean exists = Files.isRegularFile(file);
        if (exists) {
            try {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    String text = line.trim();
                    if (text.isEmpty() || text.startsWith("#") || text.startsWith("!")) continue;
                    int split = separator(text);
                    if (split < 0) {
                        config.problems.add("line without '=': " + text);
                        continue;
                    }
                    raw.put(key(text.substring(0, split)), text.substring(split + 1).trim());
                }
            } catch (IOException failure) {
                config.problems.add("could not read the file: " + failure.getMessage());
            }
        }
        config.apply(raw);
        if (!exists || !raw.keySet().containsAll(KEYS)) {
            try {
                Files.createDirectories(file.getParent());
                Files.write(file, config.render().getBytes(StandardCharsets.UTF_8));
            } catch (IOException failure) {
                config.problems.add("could not write the file: " + failure.getMessage());
            }
        }
        return config;
    }

    private static final List<String> KEYS =
            java.util.Arrays.asList(
                    "access",
                    "route",
                    "ice",
                    "allowwithoutauth",
                    "voice",
                    "voiceport",
                    "virtualport",
                    "timeoutconnect",
                    "timeoutconnected",
                    "stunservers",
                    "minecraftaddress",
                    "minecraftport",
                    "steamlog");

    /** case only: "virtualPort", "VirtualPort" and "VIRTUALPORT" are the same key */
    static String key(String text) {
        return text.trim().toLowerCase(Locale.ROOT);
    }

    private static int separator(String text) {
        int equals = text.indexOf('=');
        int colon = text.indexOf(':');
        if (equals < 0) return colon;
        if (colon < 0) return equals;
        return Math.min(equals, colon);
    }

    void apply(Map<String, String> raw) {
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            String word = key(value);
            switch (name) {
                case "access":
                    if (word.equals("everyone")) access = AccessPolicy.EVERYONE;
                    else if (word.equals("friends"))
                        access = AccessPolicy.FRIENDS_ONLY;
                    else bad(name, value, "everyone or friends");
                    break;
                case "route":
                    if (word.equals("auto")) route = TransportMode.AUTO;
                    else if (word.equals("p2p")) route = TransportMode.P2P_ONLY;
                    else if (word.equals("relay")) route = TransportMode.RELAY_ONLY;
                    else bad(name, value, "auto, p2p or relay");
                    break;
                case "ice":
                    ice = bool(name, value, ice);
                    break;
                case "allowwithoutauth":
                    allowWithoutAuth = bool(name, value, allowWithoutAuth);
                    break;
                case "voice":
                    voice = bool(name, value, voice);
                    break;
                case "voiceport":
                    voicePort = auto(word) ? 0 : number(name, value, voicePort, 1, 65535);
                    break;
                case "virtualport":
                    virtualPort = number(name, value, virtualPort, 0, 65533);
                    break;
                case "timeoutconnect":
                    timeoutConnect = number(name, value, timeoutConnect, 5, 120);
                    break;
                case "timeoutconnected":
                    timeoutConnected = number(name, value, timeoutConnected, 10, 300);
                    break;
                case "stunservers":
                    stunServers = stun(value);
                    break;
                case "minecraftaddress":
                    minecraftAddress = auto(word) ? "" : value.trim();
                    break;
                case "minecraftport":
                    minecraftPort = auto(word) ? 0 : number(name, value, minecraftPort, 1, 65535);
                    break;
                case "steamlog":
                    steamLog = bool(name, value, steamLog);
                    break;
                default:
                    problems.add("unknown setting '" + name + "', it is ignored");
            }
        }
    }

    private static boolean auto(String word) {
        return word.equals("auto");
    }

    private boolean bool(String name, String value, boolean fallback) {
        switch (key(value)) {
            case "true":
                return true;
            case "false":
                return false;
            default:
                bad(name, value, "true or false");
                return fallback;
        }
    }

    private int number(String name, String value, int fallback, int min, int max) {
        try {
            int number = Integer.parseInt(value.trim());
            if (number >= min && number <= max) return number;
        } catch (NumberFormatException ignored) {
        }
        bad(name, value, "a whole number " + min + ".." + max);
        return fallback;
    }

    private String stun(String value) {
        StringBuilder out = new StringBuilder();
        for (String part : value.split("[,;\\s]+")) {
            if (part.isEmpty()) continue;
            String server = part.toLowerCase(Locale.ROOT).startsWith("stun:") ? part : "stun:" + part;
            if (out.length() > 0) out.append(',');
            out.append(server);
        }
        if (out.length() == 0 || out.length() > 4096) {
            bad("stunServers", value, "a comma separated list like stun.cloudflare.com:3478");
            return stunServers;
        }
        return out.toString();
    }

    private void bad(String name, String value, String expected) {
        problems.add("'" + name + " = " + value + "' is not valid, expected " + expected + ". Using the default.");
    }

    // ---------------------------------------------------------------- writing

    String render() {
        String n = System.lineSeparator();
        StringBuilder out = new StringBuilder();
        out.append("# Steam Bridge Server").append(n);
        out.append("# Write keys and values exactly as shown, upper or lower case does not matter: 'route = auto' and 'Route = Auto' are the same.").append(n);
        out.append("# Changes apply on the next server start.").append(n);
        out.append("# Bans by Steam ID: steambridge/banned-steam-ids.txt (applied live). Who is online: steambridge/players.txt").append(n);
        entry(out, "Who can join over Steam.", "everyone | friends (Steam friends of the account running this server)", "access",
                access == AccessPolicy.FRIENDS_ONLY ? "friends" : "everyone");
        entry(out, "How guests connect.", "auto (direct when possible, otherwise Valve relay) | p2p (direct, relay only as a last resort) | relay (Valve relay only)", "route",
                route == TransportMode.P2P_ONLY ? "p2p" : route == TransportMode.RELAY_ONLY ? "relay" : "auto");
        entry(out, "Try direct connections (ICE). false always uses Valve relays.", "true | false", "ice", Boolean.toString(ice));
        entry(out, "Let guests in without a Steam session ticket check. false is stricter but can fail behind some NATs.", "true | false", "allowWithoutAuth", Boolean.toString(allowWithoutAuth));
        entry(out, "Voice chat (Simple Voice Chat, Plasmo Voice) over Steam.", "true | false", "voice", Boolean.toString(voice));
        entry(out, "UDP port of the voice mod on this server.", "auto (read from the voice mod config) | 1..65535", "voicePort", voicePort == 0 ? "auto" : Integer.toString(voicePort));
        entry(out, "Steam virtual port. Players must use the same virtualPort in their Steam Bridge config. Voice uses this + 1.", "0..65533", "virtualPort", Integer.toString(virtualPort));
        entry(out, "Seconds a guest has to finish connecting.", "5..120", "timeoutConnect", Integer.toString(timeoutConnect));
        entry(out, "Seconds without traffic before a connected guest is dropped.", "10..300", "timeoutConnected", Integer.toString(timeoutConnected));
        entry(out, "STUN servers used to find direct connections, comma separated.", "host:port, host:port", "stunServers", stunServers.replace(",", ", "));
        entry(out, "Where the Minecraft server listens. auto reads server-ip and server-port from server.properties.", "auto | address", "minecraftAddress", minecraftAddress.isEmpty() ? "auto" : minecraftAddress);
        entry(out, "", "auto | 1..65535", "minecraftPort", minecraftPort == 0 ? "auto" : Integer.toString(minecraftPort));
        entry(out, "Write Steam's network log (route choice, NAT problems) to the server log.", "true | false", "steamLog", Boolean.toString(steamLog));
        return out.toString();
    }

    private static void entry(StringBuilder out, String what, String values, String key, String value) {
        String n = System.lineSeparator();
        out.append(n);
        if (!what.isEmpty()) out.append("# ").append(what).append(n);
        out.append("# ").append(values).append(n);
        out.append(key).append(" = ").append(value).append(n);
    }
}
