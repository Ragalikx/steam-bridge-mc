package steambridge;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import steambridge.core.JsonSettings;
import steambridge.core.LogLimiter;
import steambridge.core.LogText;
import steambridge.core.ProblemLog;
import steambridge.core.SettingsFile;

import java.nio.file.Path;

public final class SteamBridgeConfig {
    private static final LogLimiter LOG_LIMITER = new LogLimiter(32, 30_000);

    private static final Logger LOG = LogManager.getLogger("steambridge");
    private static volatile JsonSettings settings = JsonSettings.defaults();
    private static volatile Path configDirectory;

    private SteamBridgeConfig() {}

    public static JsonSettings settings() {
        return settings;
    }

    public static boolean kickOnSameNameAsHost() {
        return "kick".equals(settings.sameNameAsHost);
    }

    public static synchronized void load(Path directory) {
        configDirectory = directory.toAbsolutePath().normalize();
        try {
            settings = SettingsFile.load(directory, settings);
        } catch (Exception failure) {
            ProblemLog.warn(
                    LOG,
                    LOG_LIMITER,
                    "SteamBridgeConfig-warn-1",
                    "Steam Bridge configuration unchanged: {}",
                    LogText.safe(failure.getMessage()));
        }
    }

    /** settings that come from somewhere else than steambridge.json (the dedicated server) */
    public static synchronized void use(JsonSettings value, Path directory) {
        settings = value;
        configDirectory = directory.toAbsolutePath().normalize();
    }

    public static Path gameDirectory() {
        Path config = configDirectory;
        return config == null || config.getParent() == null
                ? java.nio.file.Paths.get(".")
                : config.getParent();
    }
}
