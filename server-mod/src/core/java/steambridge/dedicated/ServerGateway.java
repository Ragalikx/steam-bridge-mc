/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.dedicated;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import steambridge.SteamBridgeConfig;
import steambridge.core.LinuxNativeRuntime;
import steambridge.steam.SteamServerBase.AccessPolicy;

/**
 * Loader independent start. Touches no minecraft classes, so one jar runs on every loader and
 * version: the port comes from server.properties, guests arrive as plain tcp on that port.
 */
public final class ServerGateway {
    static final Logger LOG = LogManager.getLogger("steambridge");
    private static final AtomicBoolean STARTED = new AtomicBoolean();
    private static final String NATIVES = "/steambridge/linux-runtime/linux-x64/";
    private static volatile ServerHost host;
    private static volatile ServerFiles files;

    private ServerGateway() {}

    public static void boot(String loader) {
        if (isClient(loader)) {
            LOG.info("[SteamBridge] Steam Bridge Server only runs on dedicated servers, skipping");
            return;
        }
        if (!STARTED.compareAndSet(false, true)) return;
        Thread start = new Thread(() -> start(loader), "SteamBridge-Start");
        start.setDaemon(true);
        start.start();
    }

    private static void start(String loader) {
        try {
            Path root = Paths.get("").toAbsolutePath();
            ServerConfig config = ServerConfig.load(root.resolve("config/steambridge-server.properties"));
            for (String problem : config.problems)
                LOG.warn("[SteamBridge] steambridge-server.properties: {}", problem);
            SteamBridgeConfig.use(config.toSettings(), root.resolve("config"));
            if (!config.steamLog) System.setProperty("steambridge.p2pLog", "false");
            ConsoleLog.install();
            writeAppId(root.resolve("steam_appid.txt"));
            registerLinuxNatives();

            Properties server = read(root.resolve("server.properties"));
            int port =
                    config.minecraftPort > 0
                            ? config.minecraftPort
                            : parsePort(server.getProperty("server-port"), 25565);
            String ip =
                    config.minecraftAddress.isEmpty()
                            ? server.getProperty("server-ip", "").trim()
                            : config.minecraftAddress;
            String address = ip.isEmpty() || "0.0.0.0".equals(ip) || "::".equals(ip) ? "127.0.0.1" : ip;

            if (!ServerSteam.INSTANCE.init()) {
                LOG.error(
                        "[SteamBridge] Steam is not available. Start the Steam client on this"
                                + " machine under the same OS user and sign in, then restart the"
                                + " server.");
                return;
            }
            ServerHost created = new ServerHost(config.access, address, port);
            created.setTransportMode(config.route);
            if (!created.start()) {
                LOG.error("[SteamBridge] Could not open the Steam listen socket");
                return;
            }
            host = created;
            files = new ServerFiles(created, root, config.voice ? config.voicePort : -1, port);
            files.start();
            Runtime.getRuntime().addShutdownHook(new Thread(ServerGateway::stop, "SteamBridge-Stop"));
            long id = ServerSteam.INSTANCE.localSteamId();
            LOG.info(
                    "[SteamBridge] Ready on {}: players join with Steam ID {} (access {}, route {},"
                            + " voice {}, minecraft {}:{})",
                    loader,
                    id,
                    config.access == AccessPolicy.FRIENDS_ONLY ? "friends" : "everyone",
                    config.route.name().toLowerCase(Locale.ROOT),
                    config.voice ? "on" : "off",
                    address,
                    port);
            Files.write(
                    root.resolve("steambridge/steam-id.txt"),
                    (id + System.lineSeparator()).getBytes(StandardCharsets.US_ASCII));
        } catch (Throwable failure) {
            LOG.error("[SteamBridge] Failed to start", failure);
        }
    }

    static void stop() {
        ServerHost current = host;
        host = null;
        ServerFiles sync = files;
        files = null;
        if (sync != null) sync.stop();
        try {
            if (current != null) current.stop();
        } finally {
            ServerSteam.INSTANCE.shutdown();
        }
    }

    /** asks the loader, probing client classes on forge throws from its dist cleaner */
    static boolean isClient(String loader) {
        if ("fabric".equals(loader)) return false; // fabric.mod.json already says server only
        for (String name :
                new String[] {
                    "net.neoforged.fml.loading.FMLEnvironment",
                    "net.minecraftforge.fml.loading.FMLEnvironment"
                }) {
            try {
                Class<?> env = Class.forName(name);
                Object dist;
                try {
                    dist = env.getField("dist").get(null);
                } catch (NoSuchFieldException newer) {
                    dist = env.getMethod("getDist").invoke(null);
                }
                return dist != null && "CLIENT".equals(dist.toString());
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            }
        }
        return false;
    }


    private static void registerLinuxNatives() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux")) return;
        try {
            LinuxNativeRuntime.register(1, name -> ServerGateway.class.getResourceAsStream(NATIVES + name));
        } catch (IllegalStateException alreadyRegistered) {
            LOG.debug("[SteamBridge] Linux natives already registered");
        }
    }

    private static void writeAppId(Path target) throws IOException {
        if (Files.isSymbolicLink(target)) return;
        if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
                && Files.size(target) <= 64
                && "480".equals(new String(Files.readAllBytes(target), StandardCharsets.US_ASCII).trim()))
            return;
        Files.write(target, "480".getBytes(StandardCharsets.US_ASCII));
    }

    private static Properties read(Path file) {
        Properties properties = new Properties();
        if (!Files.isRegularFile(file)) return properties;
        try (InputStream in = Files.newInputStream(file)) {
            properties.load(in);
        } catch (IOException failure) {
            LOG.warn("[SteamBridge] Could not read {}: {}", file.getFileName(), failure.getMessage());
        }
        return properties;
    }



    static int parsePort(String value, int fallback) {
        try {
            int port = Integer.parseInt(value == null ? "" : value.trim());
            return port > 0 && port < 65536 ? port : fallback;
        } catch (NumberFormatException bad) {
            return fallback;
        }
    }
}
