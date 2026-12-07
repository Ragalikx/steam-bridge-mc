/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import steambridge.steam.SteamConnectionStatus;
import steambridge.steam.SteamManager;
import steambridge.steam.SteamServer;
import steambridge.steam.SteamSocial;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Steam session roster, laid out like the vanilla server list. */
public class GuiSteamHostManagement extends Screen {
    private static final int HEADER_H = 33;
    private static final int FOOTER_H = 60;
    private static final int ROW_H = 36;
    private static final int ROW_W = 305;
    private static final int BUTTON_W = 100;
    private static final long SNAPSHOT_REFRESH_INTERVAL_MS = 1000L;

    private final Screen parent;
    private SteamServer server;
    private String inviteStatus = "steambridge.gui.invite";
    private long inviteStatusAt;
    private String snapshotKey = "";
    private long selectedId;
    private int scroll;
    private Button kick;
    private Button ban;

    private List<SteamServer.PlayerSnapshot> cachedSnaps = java.util.Collections.emptyList();
    private long lastSnapRefreshMs = 0L;
    // smoothed ping per player, raw steam rtt jumps every poll
    private final Map<Long, Double> smoothedPing = new HashMap<>();

    public GuiSteamHostManagement(Screen parent) {
        super(Component.translatable("steambridge.gui.management"));
        this.parent = parent;
    }

    private String rosterKey(List<? extends Object> snaps) {
        if (server == null || !server.isRunning()) return "stopped";
        StringBuilder key = new StringBuilder("r");
        for (Object snap : snaps)
            key.append(',').append(((SteamServer.PlayerSnapshot) snap).getSteamId());
        return key.toString();
    }

    private List<SteamServer.PlayerSnapshot> snapshots() {
        if (server == null || !server.isRunning()) {
            cachedSnaps = java.util.Collections.emptyList();
            return cachedSnaps;
        }
        long now = System.currentTimeMillis();
        if (now - lastSnapRefreshMs >= SNAPSHOT_REFRESH_INTERVAL_MS) {
            cachedSnaps = server.getPlayerSnapshots();
            lastSnapRefreshMs = now;
            for (SteamServer.PlayerSnapshot snap : cachedSnaps) {
                SteamConnectionStatus status = snap.getConnectionStatus();
                if (status == null || status.getPingMs() < 0) {
                    smoothedPing.remove(snap.getSteamId());
                    continue;
                }
                smoothedPing.merge(
                        snap.getSteamId(),
                        (double) status.getPingMs(),
                        (old, fresh) -> old * 0.6 + fresh * 0.4);
            }
        }
        return cachedSnaps;
    }

    private SteamServer.PlayerSnapshot selected() {
        for (SteamServer.PlayerSnapshot snap : cachedSnaps)
            if (snap.getSteamId() == selectedId) return snap;
        return null;
    }

    private void chooseInviteFriend() {
        this.minecraft.setScreen(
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

    @Override
    protected void extractBlurredBackground(GuiGraphicsExtractor graphics) {}

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        this.server = SteamManager.getInstance().getActiveServer();
        snapshotKey = rosterKey(snapshots());

        int left = this.width / 2 - (BUTTON_W * 3 + 8) / 2;
        int row1 = this.height - 52;
        int row2 = this.height - 28;

        this.addRenderableWidget(
                Button.builder(Component.translatable(inviteStatus), b -> chooseInviteFriend())
                        .bounds(left, row1, BUTTON_W, 20)
                        .build());
        kick =
                this.addRenderableWidget(
                        Button.builder(
                                        Component.translatable("steambridge.gui.kick"),
                                        b -> {
                                            SteamServer.PlayerSnapshot snap = selected();
                                            if (server != null && snap != null) {
                                                server.kickPlayer(snap.getSteamId());
                                                lastSnapRefreshMs = 0L;
                                                selectedId = 0L;
                                                this.rebuildWidgets();
                                            }
                                        })
                                .bounds(left + BUTTON_W + 4, row1, BUTTON_W, 20)
                                .build());
        ban =
                this.addRenderableWidget(
                        Button.builder(
                                        Component.translatable("steambridge.gui.ban"),
                                        b -> {
                                            SteamServer.PlayerSnapshot snap = selected();
                                            if (server != null && snap != null) {
                                                server.banPlayer(snap.getSteamId());
                                                lastSnapRefreshMs = 0L;
                                                selectedId = 0L;
                                                this.rebuildWidgets();
                                            }
                                        })
                                .bounds(left + (BUTTON_W + 4) * 2, row1, BUTTON_W, 20)
                                .build());

        int bans = server != null ? server.getBanRecords().size() : 0;
        this.addRenderableWidget(
                Button.builder(
                                Component.translatable("steambridge.gui.banned_count", bans),
                                b -> this.minecraft.setScreen(new GuiSteamBanList(this, server)))
                        .bounds(left, row2, BUTTON_W, 20)
                        .build());
        this.addRenderableWidget(
                Button.builder(
                                Component.translatable("steambridge.gui.diagnostics"),
                                b ->
                                        b.setMessage(
                                                Component.translatable(
                                                        SteamManager.getInstance().saveDiagnostics()
                                                                ? "steambridge.gui.diagnostics_saved"
                                                                : "steambridge.gui.diagnostics_failed")))
                        .bounds(left + BUTTON_W + 4, row2, BUTTON_W, 20)
                        .build());
        this.addRenderableWidget(
                Button.builder(
                                Component.translatable("gui.back"),
                                b -> this.minecraft.setScreen(parent))
                        .bounds(left + (BUTTON_W + 4) * 2, row2, BUTTON_W, 20)
                        .build());
        updateActionButtons();
    }

    private void updateActionButtons() {
        boolean hasSelection = server != null && server.isRunning() && selected() != null;
        if (kick != null) kick.active = hasSelection;
        if (ban != null) ban.active = hasSelection;
    }

    @Override
    public void tick() {
        super.tick();
        if (!"steambridge.gui.invite".equals(inviteStatus)
                && System.currentTimeMillis() - inviteStatusAt > 3000L) {
            inviteStatus = "steambridge.gui.invite";
            snapshotKey = "";
        }
        if (server != null) {
            List<SteamServer.PlayerSnapshot> snaps = snapshots();
            if (!rosterKey(snaps).equals(snapshotKey)) {
                if (selected() == null) selectedId = 0L;
                this.rebuildWidgets();
            }
        }
        updateActionButtons();
    }

    private int listTop() {
        return HEADER_H + 4;
    }

    private int listBottom() {
        return this.height - FOOTER_H - 4;
    }

    private int visibleRows() {
        return Math.max(1, (listBottom() - listTop()) / ROW_H);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, cachedSnaps.size() - visibleRows());
        scroll = Math.max(0, Math.min(max, scroll + (scrollY > 0 ? -1 : 1)));
        return true;
    }

    @Override
    public boolean mouseClicked(
            net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT)
            return false;
        int left = this.width / 2 - ROW_W / 2;
        if (event.x() < left || event.x() > left + ROW_W) return false;
        int row = (int) ((event.y() - listTop()) / ROW_H);
        if (event.y() < listTop() || row >= visibleRows()) return false;
        int index = scroll + row;
        if (index < 0 || index >= cachedSnaps.size()) return false;
        selectedId = cachedSnaps.get(index).getSteamId();
        updateActionButtons();
        return true;
    }

    private static int pingColor(double ping) {
        if (ping < 80) return 0xFF55FF55;
        if (ping < 150) return 0xFFFFFF55;
        if (ping < 300) return 0xFFFFAA00;
        return 0xFFFF5555;
    }

    private static int pingBars(double ping) {
        if (ping < 80) return 4;
        if (ping < 150) return 3;
        if (ping < 300) return 2;
        return 1;
    }

    @Override
    public void extractBackground(
            GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTicks) {
        super.extractBackground(g, mouseX, mouseY, partialTicks);
        g.fill(0, 0, this.width, HEADER_H, 0x40000000);
        g.fill(0, HEADER_H, this.width, HEADER_H + 1, 0x60FFFFFF);
        g.fill(0, this.height - FOOTER_H - 1, this.width, this.height - FOOTER_H, 0x60FFFFFF);
        g.fill(0, this.height - FOOTER_H, this.width, this.height, 0x40000000);
        g.fill(0, HEADER_H + 1, this.width, this.height - FOOTER_H - 1, 0x80000000);
    }

    @Override
    public void extractRenderState(
            GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTicks) {
        super.extractRenderState(g, mouseX, mouseY, partialTicks);
        g.centeredText(
                this.font, I18n.get("steambridge.gui.management"), this.width / 2, 12, 0xFFFFFFFF);

        if (server == null || !server.isRunning()) {
            g.centeredText(
                    this.font,
                    I18n.get("steambridge.gui.not_running"),
                    this.width / 2,
                    listTop() + 12,
                    0xFFFF5555);
            return;
        }

        List<SteamServer.PlayerSnapshot> snaps = snapshots();
        if (snaps.isEmpty()) {
            g.centeredText(
                    this.font,
                    I18n.get("steambridge.gui.no_players"),
                    this.width / 2,
                    listTop() + 12,
                    0xFFAAAAAA);
            return;
        }

        int left = this.width / 2 - ROW_W / 2;
        int rows = Math.min(visibleRows(), snaps.size() - scroll);
        for (int i = 0; i < rows; i++) {
            SteamServer.PlayerSnapshot snap = snaps.get(scroll + i);
            int y = listTop() + i * ROW_H;

            if (snap.getSteamId() == selectedId) {
                g.fill(left - 2, y - 2, left + ROW_W + 2, y + ROW_H - 2, 0xFFFFFFFF);
                g.fill(left - 1, y - 1, left + ROW_W + 1, y + ROW_H - 3, 0xFF000000);
            } else if (mouseX >= left && mouseX <= left + ROW_W && mouseY >= y && mouseY < y + ROW_H - 2) {
                g.fill(left - 1, y - 1, left + ROW_W + 1, y + ROW_H - 3, 0x30FFFFFF);
            }

            String avatar = SteamSocial.ProfileCache.get().getAvatarTexture(snap.getSteamId());
            if (avatar != null && !avatar.isEmpty()) {
                g.blit(
                        net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,
                        Identifier.parse(avatar),
                        left + 2,
                        y + 1,
                        0.0F,
                        0.0F,
                        32,
                        32,
                        32,
                        32);
            } else {
                g.fill(left + 2, y + 1, left + 34, y + 33, 0xFF3A3A3A);
            }

            SteamConnectionStatus status = snap.getConnectionStatus();
            boolean active = status != null && status.isConnectionActive();
            String route =
                    !active
                            ? I18n.get("steambridge.gui.conn_pending")
                            : I18n.get(
                                    status.isUsingRelay()
                                            ? "steambridge.gui.conn_relay"
                                            : "steambridge.gui.conn_p2p");
            String detail =
                    snap.getMinecraftName().isEmpty()
                            ? route
                            : snap.getMinecraftName() + " · " + route;
            int textX = left + 40;
            g.text(this.font, snap.getSteamName(), textX, y + 6, 0xFFFFFFFF);
            g.text(this.font, detail, textX, y + 19, 0xFF808080);

            Double ping = smoothedPing.get(snap.getSteamId());
            int right = left + ROW_W - 4;
            if (active && ping != null) {
                int color = pingColor(ping);
                int bars = pingBars(ping);
                for (int b = 0; b < 4; b++) {
                    int barH = 2 + b * 2;
                    int bx = right - 16 + b * 4;
                    g.fill(bx, y + 14 - barH, bx + 3, y + 14, b < bars ? color : 0xFF404040);
                }
                String ms = Math.round(ping) + " ms";
                g.text(this.font, ms, right - this.font.width(ms), y + 19, color);
            } else {
                String dots = "· · ·";
                g.text(this.font, dots, right - this.font.width(dots), y + 10, 0xFF808080);
            }
        }
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(parent);
    }
}
