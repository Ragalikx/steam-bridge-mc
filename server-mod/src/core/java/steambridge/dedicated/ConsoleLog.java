/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.dedicated;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.IllegalFormatException;
import java.util.Map;
import steambridge.core.SessionLog;

/** session events (joined, left, timeout, kicked...) go to the server console in english */
final class ConsoleLog {
    private static final Map<String, String> TEXT = new HashMap<>();

    private ConsoleLog() {}

    static void install() {
        try (InputStream in = ConsoleLog.class.getResourceAsStream("/steambridge/dedicated/log_en.json")) {
            if (in != null) {
                JsonObject json =
                        JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                                .getAsJsonObject();
                json.entrySet().forEach(e -> TEXT.put(e.getKey(), e.getValue().getAsString()));
            }
        } catch (Exception failure) {
            ServerGateway.LOG.debug("[SteamBridge] No log texts: {}", failure.getMessage());
        }
        SessionLog.setSink(ConsoleLog::print);
    }

    static String format(String key, Object[] args) {
        String template = TEXT.get(key);
        if (template == null) return key;
        try {
            return String.format(template, args);
        } catch (IllegalFormatException bad) {
            return template;
        }
    }

    private static void print(SessionLog.Entry entry) {
        String line = "[SteamBridge] " + format(entry.key, entry.args);
        switch (entry.level) {
            case ERROR:
                ServerGateway.LOG.error(line);
                break;
            case WARN:
                ServerGateway.LOG.warn(line);
                break;
            default:
                ServerGateway.LOG.info(line);
        }
    }
}
