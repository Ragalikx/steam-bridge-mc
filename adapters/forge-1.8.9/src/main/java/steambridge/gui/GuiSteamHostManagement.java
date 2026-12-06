/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import steambridge.steam.SteamConnectionStatus;
import steambridge.steam.SteamManager;
import steambridge.steam.SteamServer;

import java.io.IOException;
import java.util.List;

public class GuiSteamHostManagement extends GuiScreen {
    private final GuiScreen parent;
    private SteamServer server;
    private String inviteStatus = "steambridge.gui.invite";
    private long inviteStatusAt;
    private String snapshotKey = "";

    private String rosterKey(List<? extends Object> snaps) {
        if (server == null || !server.isRunning()) return "stopped";
        StringBuilder key = new StringBuilder("r");
        for (Object snap : snaps)
            key.append(',').append(((SteamServer.PlayerSnapshot) snap).getSteamId());
        return key.toString();
    }
    private static final int BUTTON_BACK = 0;
    private static final int BUTTON_BAN_LIST = 1;
    private static final int BUTTON_DIAGNOSTICS = 2;

    /** Live status (incl. per-player ping) is a native Steam call; poll it at most this often. */
    private static final long SNAPSHOT_REFRESH_INTERVAL_MS = 1000L;

    private List<SteamServer.PlayerSnapshot> cachedSnaps = java.util.Collections.emptyList();
    private long lastSnapRefreshMs = 0L;

    /**
     * Returns player snapshots, refreshed at most once per second. drawScreen runs every frame, so
     * calling the server (and its native ping query) directly there would fire dozens of native
     * calls per second and make the ping value jitter every frame. All on-screen consumers share
     * this cache so button indices stay consistent with the roster.
     */
    private List<SteamServer.PlayerSnapshot> snapshots() {
        if (server == null || !server.isRunning()) {
            cachedSnaps = java.util.Collections.emptyList();
            return cachedSnaps;
        }
        long now = System.currentTimeMillis();
        if (now - lastSnapRefreshMs >= SNAPSHOT_REFRESH_INTERVAL_MS) {
            cachedSnaps = server.getPlayerSnapshots();
            lastSnapRefreshMs = now;
        }
        return cachedSnaps;
    }

    private void chooseInviteFriend() {
        this.mc.displayGuiScreen(
                new GuiSteamFriends(
                        this,
                        null,
                        id -> {
                            inviteStatus =
                                    SteamManager.getInstance().inviteFriend(Long.parseLong(id))
                                            ? "steambridge.gui.invite_sent"
                                            : "steambridge.gui.invite_failed";
                            inviteStatusAt = System.currentTimeMillis();
                        }));
    }

    public GuiSteamHostManagement(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void initGui() {
        snapshotKey = rosterKey(snapshots());
        this.server = SteamManager.getInstance().getActiveServer();
        this.buttonList.clear();
        this.buttonList.add(
                GuiButtons.create(
                        3,
                        this.fontRendererObj,
                        8,
                        10,
                        net.minecraft.client.resources.I18n.format(inviteStatus),
                        60,
                        96));
        this.buttonList.add(
                GuiButtons.create(
                        BUTTON_DIAGNOSTICS,
                        this.fontRendererObj,
                        8,
                        this.height - 30,
                        net.minecraft.client.resources.I18n.format("steambridge.gui.diagnostics"),
                        80,
                        96));

        this.buttonList.add(
                GuiButtons.createCentered(
                        BUTTON_BACK,
                        this.fontRendererObj,
                        this.width / 2,
                        this.height - 30,
                        net.minecraft.client.resources.I18n.format("gui.back"),
                        100,
                        this.width - 20));

        String bannedText = net.minecraft.client.resources.I18n.format("steambridge.gui.banned");
        this.buttonList.add(
                GuiButtons.createRightAligned(
                        BUTTON_BAN_LIST,
                        this.fontRendererObj,
                        this.width - 8,
                        10,
                        bannedText,
                        60,
                        140));

        updatePlayerButtons();
    }

    private void updatePlayerButtons() {
        this.buttonList.removeIf(b -> b.id >= 100);
        if (server != null && server.isRunning()) {
            List<SteamServer.PlayerSnapshot> snaps = snapshots();
            snapshotKey = rosterKey(snaps);
            int yStart = 40;
            String kickText = net.minecraft.client.resources.I18n.format("steambridge.gui.kick");
            String banText = net.minecraft.client.resources.I18n.format("steambridge.gui.ban");
            for (int i = 0; i < snaps.size(); i++) {
                int y = yStart + (i * 25);
                this.buttonList.add(
                        GuiButtons.create(
                                100 + i,
                                this.fontRendererObj,
                                this.width / 2 + 50,
                                y,
                                kickText,
                                40,
                                80));
                this.buttonList.add(
                        GuiButtons.createRightAligned(
                                200 + i, this.fontRendererObj, this.width - 8, y, banText, 40, 80));
            }
        }
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (!"steambridge.gui.invite".equals(inviteStatus)
                && System.currentTimeMillis() - inviteStatusAt > 3000L) {
            inviteStatus = "steambridge.gui.invite";
            snapshotKey = "";
        }
        if (server != null) {
            List<SteamServer.PlayerSnapshot> snaps = snapshots();
            if (!rosterKey(snaps).equals(snapshotKey)) {
                updatePlayerButtons();
            }
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) throws IOException {
        if (button.id == 3) {
            chooseInviteFriend();
            return;
        }
        if (button.id == BUTTON_DIAGNOSTICS) {
            boolean saved = SteamManager.getInstance().saveDiagnostics();
            button.displayString =
                    net.minecraft.client.resources.I18n.format(
                            saved
                                    ? "steambridge.gui.diagnostics_saved"
                                    : "steambridge.gui.diagnostics_failed");
            return;
        }

        if (button.id == BUTTON_BACK) {
            this.mc.displayGuiScreen(parent);
        } else if (button.id == BUTTON_BAN_LIST) {
            this.mc.displayGuiScreen(new GuiSteamBanList(this, server));
        } else if (button.id >= 100 && button.id < 200) {
            // Kick - resolve against the same cached roster the buttons were built from.
            int idx = button.id - 100;
            List<SteamServer.PlayerSnapshot> snaps = cachedSnaps;
            if (idx < snaps.size()) {
                server.kickPlayer(snaps.get(idx).getSteamId());
                lastSnapRefreshMs = 0L;
            }
        } else if (button.id >= 200 && button.id < 300) {
            // Ban - resolve against the same cached roster the buttons were built from.
            int idx = button.id - 200;
            List<SteamServer.PlayerSnapshot> snaps = cachedSnaps;
            if (idx < snaps.size()) {
                server.banPlayer(snaps.get(idx).getSteamId());
                lastSnapRefreshMs = 0L;
            }
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();
        this.drawCenteredString(
                this.fontRendererObj,
                net.minecraft.client.resources.I18n.format("steambridge.gui.management"),
                this.width / 2,
                10,
                16777215);

        if (server != null && server.isRunning()) {
            List<SteamServer.PlayerSnapshot> snaps = snapshots();
            int yStart = 40;

            if (snaps.isEmpty()) {
                this.drawCenteredString(
                        this.fontRendererObj,
                        net.minecraft.client.resources.I18n.format("steambridge.gui.no_players"),
                        this.width / 2,
                        yStart + 10,
                        0xAAAAAA);
            } else {
                for (int i = 0; i < snaps.size(); i++) {
                    SteamServer.PlayerSnapshot snap = snaps.get(i);
                    int y = yStart + (i * 25);

                    String avatar =
                            steambridge.steam.SteamSocial.ProfileCache.get()
                                    .getAvatarTexture(snap.getSteamId());
                    if (avatar != null && !avatar.isEmpty()) {
                        this.mc
                                .getTextureManager()
                                .bindTexture(new net.minecraft.util.ResourceLocation(avatar));
                        net.minecraft.client.renderer.GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
                        net.minecraft.client.gui.Gui.drawModalRectWithCustomSizedTexture(
                                this.width / 2 - 170, y + 2, 0, 0, 16, 16, 16, 16);
                    }

                    SteamConnectionStatus status = snap.getConnectionStatus();
                    String pingStr =
                            (status != null && status.getPingMs() >= 0)
                                    ? status.getPingMs() + "ms"
                                    : "~";
                    String connType =
                            (status != null && status.isConnectionActive())
                                    ? (status.isUsingRelay()
                                            ? net.minecraft.client.resources.I18n.format(
                                                    "steambridge.gui.conn_relay")
                                            : net.minecraft.client.resources.I18n.format(
                                                    "steambridge.gui.conn_p2p"))
                                    : "?";
                    this.drawString(
                            this.fontRendererObj,
                            snap.getSteamName()
                                    + (snap.getMinecraftName().isEmpty()
                                            ? " "
                                            : " (" + snap.getMinecraftName() + ") ")
                                    + pingStr
                                    + " ["
                                    + connType
                                    + "]",
                            this.width / 2 - 150,
                            y + 2,
                            16777215);
                    drawString(
                            this.fontRendererObj,
                            (status == null ? "Steam: ?" : status.queueSummary()),
                            this.width / 2 - 150,
                            y + 13,
                            0xFFAAAAAA);
                }
            }
        } else {
            this.drawCenteredString(
                    this.fontRendererObj,
                    net.minecraft.client.resources.I18n.format("steambridge.gui.not_running"),
                    this.width / 2,
                    50,
                    16733525);
        }

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws java.io.IOException {
        if (keyCode == 1) {
            this.mc.displayGuiScreen(parent);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }
}
