/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.dedicated;

import steambridge.steam.SteamGameClient;
import steambridge.steam.SteamRuntime;

/** steam runtime for a dedicated server, no client side at all */
final class ServerSteam extends SteamRuntime<SteamGameClient, ServerHost> {
    static final ServerSteam INSTANCE = new ServerSteam();

    private ServerSteam() {}

    @Override
    protected void clearProfiles() {}

    @Override
    protected void invalidateProfile(long steamId, boolean avatar) {}

    @Override
    public void handleSteamShutdown() {
        LOG.error("[SteamBridge] Steam closed, players can not join over Steam until it is back");
        running.set(false);
        signalReceiveWake();
        ServerHost host = activeServer;
        if (host != null) host.stop();
        Thread cleanup = new Thread(this::shutdown, "SteamBridge-Shutdown");
        cleanup.setDaemon(true);
        cleanup.start();
    }
}
