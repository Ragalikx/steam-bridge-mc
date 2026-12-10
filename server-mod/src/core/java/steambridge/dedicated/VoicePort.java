/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.dedicated;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the udp port of the voice mod from its own config, so guests' voice from Steam goes to the
 * right place. Simple Voice Chat: port in voicechat-server.properties (-1 = minecraft port).
 * Plasmo Voice: [host] port in config.toml (0 = minecraft port).
 */
final class VoicePort {
    private static final Pattern SVC_PORT = Pattern.compile("(?m)^\\s*port\\s*=\\s*(-?\\d+)\\s*$");
    private static final Pattern PLASMO_HOST =
            Pattern.compile("(?ms)^\\s*\\[host\\]\\s*$(.*?)(?=^\\s*\\[|\\z)");
    private static final Pattern PLASMO_PORT = Pattern.compile("(?m)^\\s*port\\s*=\\s*(\\d+)\\s*$");

    private VoicePort() {}

    /** 0 when no voice mod config is there (yet) */
    static int detect(Path root, int minecraftPort) {
        String svc = read(root.resolve("config/voicechat/voicechat-server.properties"));
        if (svc != null) return svcPort(svc, minecraftPort);
        String plasmo = read(root.resolve("config/plasmovoice/config.toml"));
        if (plasmo != null) return plasmoPort(plasmo, minecraftPort);
        return 0;
    }

    static int svcPort(String text, int minecraftPort) {
        Matcher m = SVC_PORT.matcher(text);
        if (!m.find()) return 24454;
        int port = Integer.parseInt(m.group(1));
        return port == -1 ? minecraftPort : valid(port, 24454);
    }

    static int plasmoPort(String text, int minecraftPort) {
        Matcher host = PLASMO_HOST.matcher(text);
        if (host.find()) {
            Matcher m = PLASMO_PORT.matcher(host.group(1));
            if (m.find()) {
                int port = Integer.parseInt(m.group(1));
                return port == 0 ? minecraftPort : valid(port, minecraftPort);
            }
        }
        return minecraftPort;
    }

    private static int valid(int port, int fallback) {
        return port > 0 && port <= 65535 ? port : fallback;
    }

    private static String read(Path file) {
        try {
            return Files.isRegularFile(file)
                    ? new String(Files.readAllBytes(file), StandardCharsets.UTF_8)
                    : null;
        } catch (Exception unreadable) {
            return null;
        }
    }
}
