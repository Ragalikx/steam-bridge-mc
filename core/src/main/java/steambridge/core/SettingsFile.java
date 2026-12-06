package steambridge.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SettingsFile {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern LEGACY =
            Pattern.compile(
                    "^(?:[BIS]:)?\"?([A-Za-z][A-Za-z0-9]*(?: [A-Za-z0-9]+)*)\"?\\s*=\\s*(.*)$");

    private SettingsFile() {}

    public static JsonSettings load(Path directory, JsonSettings current) throws IOException {
        Path json = directory.resolve("steambridge.json");
        if (Files.exists(json)) return JsonSettings.parse(parse(read(json)), current);
        JsonSettings migrated = current;
        for (String name :
                new String[] {
                    "steambridge-client.toml", "steambridge-common.toml", "steambridge.cfg"
                }) {
            Path legacy = directory.resolve(name);
            if (Files.isRegularFile(legacy)) {
                migrated = JsonSettings.parse(legacy(read(legacy)), current);
                break;
            }
        }
        try {
            save(json, migrated);
        } catch (IOException failure) {
            // keep the migrated values even if the new file cant be written
        }
        return migrated;
    }

    private static String read(Path file) throws IOException {
        if (Files.size(file) > 1024 * 1024) throw new IOException("Configuration exceeds 1 MiB");
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length > 1024 * 1024) throw new IOException("Configuration exceeds 1 MiB");
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static JsonObject parse(String text) {
        JsonElement value = new JsonParser().parse(text);
        if (value == null || !value.isJsonObject())
            throw new IllegalArgumentException("Configuration must be an object");
        return value.getAsJsonObject();
    }

    static JsonObject legacy(String text) {
        JsonObject result = new JsonObject();
        for (String line : text.split("\\r?\\n")) {
            Matcher matcher = LEGACY.matcher(line.trim());
            if (!matcher.matches()) continue;
            String normalized = matcher.group(1).replace(" ", "").toLowerCase(Locale.ROOT);
            String key = null;
            for (String candidate :
                    new String[] {
                        "allowWithoutAuth",
                        "virtualPort",
                        "interceptUdp",
                        "disableOnlineModeOnPublish",
                        "sameNameAsHost",
                        "timeoutInitialSec",
                        "timeoutConnectedSec",
                        "timeoutInitialMs",
                        "timeoutConnectedMs",
                        "stunServers",
                        "iceEnabled"
                    }) {
                if (normalized.equals(candidate.toLowerCase(Locale.ROOT))) key = candidate;
            }
            if (normalized.equals("timeoutinitialseconds")) key = "timeoutInitialSec";
            if (normalized.equals("timeoutconnectedseconds")) key = "timeoutConnectedSec";
            if (key == null) continue;
            String raw = matcher.group(2).trim();
            if (key.equals("sameNameAsHost") || key.equals("stunServers")) {
                result.addProperty(key, legacyString(raw));
            } else {
                int comment = raw.indexOf('#');
                if (comment >= 0) raw = raw.substring(0, comment).trim();
                result.add(key, new JsonParser().parse(raw));
            }
        }
        return result;
    }

    private static String legacyString(String raw) {
        if (!raw.isEmpty() && (raw.charAt(0) == '"' || raw.charAt(0) == '\'')) {
            char quote = raw.charAt(0);
            StringBuilder value = new StringBuilder();
            for (int i = 1; i < raw.length(); i++) {
                char c = raw.charAt(i);
                if (c == quote) return value.toString();
                if (c == '\\' && quote == '"' && i + 1 < raw.length()) c = raw.charAt(++i);
                value.append(c);
            }
            return value.toString();
        }
        // forge cfg strings are unquoted and may contain '#' only as part of a value
        int comment = raw.indexOf(" #");
        return (comment >= 0 ? raw.substring(0, comment) : raw).trim();
    }

    public static void save(Path path, JsonSettings settings) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        Path temporary =
                Files.createTempFile(
                        path.toAbsolutePath().getParent(), "steambridge-", ".json.tmp");
        try {
            Files.write(temporary, GSON.toJson(settings.toJson()).getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(
                        temporary,
                        path,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
