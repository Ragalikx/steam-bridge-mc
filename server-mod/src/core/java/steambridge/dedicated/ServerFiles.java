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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import steambridge.core.SteamAddress;
import steambridge.steam.SteamBanStore;
import steambridge.steam.SteamConnectionStatus;
import steambridge.steam.SteamServerBase.PlayerSnapshot;

/**
 * Plain files instead of commands, so nothing depends on minecraft's command classes:
 * steambridge/players.txt shows who is on over Steam, steambridge/banned-steam-ids.txt is read back
 * every few seconds (add a line to ban, remove it to unban).
 */
final class ServerFiles {
    private static final String BANS_HEADER =
            "# Steam IDs that can not join over Steam, one per line. Save the file, it is applied"
                    + " within 5 seconds.\n"
                    + "# Vanilla /kick and /ban by player name work too. Never use /ban-ip on Steam"
                    + " players: they all come from 127.0.0.1.\n";

    private final ServerHost host;
    private final Path players;
    private final Path bans;
    private final ScheduledExecutorService timer =
            Executors.newSingleThreadScheduledExecutor(
                    task -> {
                        Thread thread = new Thread(task, "SteamBridge-Files");
                        thread.setDaemon(true);
                        return thread;
                    });
    private long bansSeen = -1L;
    private final Path root;
    private final int voicePort; // -1 off, 0 auto
    private final int minecraftPort;
    private int voiceTarget;

    ServerFiles(ServerHost host, Path root, int voicePort, int minecraftPort) {
        this.host = host;
        this.root = root;
        this.voicePort = voicePort;
        this.minecraftPort = minecraftPort;
        Path directory = root.resolve("steambridge");
        this.players = directory.resolve("players.txt");
        this.bans = directory.resolve("banned-steam-ids.txt");
    }

    void start() {
        timer.scheduleWithFixedDelay(this::tick, 0, 5, TimeUnit.SECONDS);
    }

    void stop() {
        timer.shutdownNow();
        try {
            Files.write(players, "# server stopped\n".getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
        }
    }

    private void tick() {
        try {
            Files.createDirectories(players.getParent());
            syncBans();
            writePlayers();
            syncVoice();
        } catch (Throwable failure) {
            ServerGateway.LOG.debug("[SteamBridge] file sync failed: {}", failure.getMessage());
        }
    }

    /** voice mods write their config on first start, so this keeps looking */
    private void syncVoice() {
        if (voicePort < 0) return;
        int port = voicePort > 0 ? voicePort : VoicePort.detect(root, minecraftPort);
        if (port <= 0 || port == voiceTarget) return;
        voiceTarget = port;
        steambridge.proxy.SteamUdpProxy.getInstance().registerBoundPort(port);
        ServerGateway.LOG.info("[SteamBridge] Voice over Steam goes to udp port {}", port);
    }

    private void writePlayers() throws IOException {
        StringBuilder out = new StringBuilder("# Steam players online, updated every 5 seconds\n");
        for (PlayerSnapshot player : host.getPlayerSnapshots()) {
            SteamConnectionStatus status = player.getConnectionStatus();
            String route =
                    status == null || !status.isConnectionActive()
                            ? "connecting"
                            : (status.isUsingRelay() ? "relay " : "direct ") + status.getPingMs() + " ms";
            String nick = player.getMinecraftName().isEmpty() ? "-" : player.getMinecraftName();
            out.append(nick)
                    .append("  ")
                    .append(player.getSteamName())
                    .append("  ")
                    .append(player.getSteamId())
                    .append("  ")
                    .append(route)
                    .append('\n');
        }
        write(players, out.toString());
    }

    private void syncBans() throws IOException {
        if (!Files.exists(bans)) {
            writeBans();
            return;
        }
        long modified = Files.getLastModifiedTime(bans).toMillis();
        if (modified == bansSeen) return;
        Set<Long> wanted = new LinkedHashSet<>();
        for (String line : Files.readAllLines(bans, StandardCharsets.UTF_8)) {
            String text = line.contains("#") ? line.substring(0, line.indexOf('#')) : line;
            text = text.trim();
            if (text.isEmpty()) continue;
            long id = SteamAddress.parse(text.split("\\s+")[0]);
            if (id != 0L) wanted.add(id);
            else ServerGateway.LOG.warn("[SteamBridge] banned-steam-ids.txt: not a Steam ID: {}", text);
        }
        Set<Long> current = new LinkedHashSet<>();
        for (SteamBanStore.Record record : host.getBanRecords()) current.add(record.getSteamId());
        for (long id : wanted) if (!current.contains(id)) host.banPlayer(id);
        for (long id : current)
            if (!wanted.contains(id) && host.unbanPlayer(id))
                ServerGateway.LOG.info("[SteamBridge] {} unbanned", id);
        writeBans();
    }

    /** rewrites the file with names next to the ids */
    private void writeBans() throws IOException {
        StringBuilder out = new StringBuilder(BANS_HEADER);
        List<SteamBanStore.Record> records = new ArrayList<>(host.getBanRecords());
        for (SteamBanStore.Record record : records) {
            out.append(record.getSteamId());
            String name = record.getSteamName();
            String nick = record.getMinecraftName();
            if ((name != null && !name.isEmpty()) || (nick != null && !nick.isEmpty()))
                out.append("  # ")
                        .append(name == null ? "" : name)
                        .append(nick == null || nick.isEmpty() ? "" : " (" + nick + ")");
            out.append('\n');
        }
        write(bans, out.toString());
        bansSeen = Files.getLastModifiedTime(bans).toMillis();
    }

    private static void write(Path file, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (Files.exists(file) && java.util.Arrays.equals(Files.readAllBytes(file), bytes)) return;
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(temp, bytes);
        Files.move(
                temp,
                file,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }
}
