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
    // kept across rebuilds and reopening the screen
    private static String diagnosticsKey = "steambridge.gui.diagnostics";
    private static final java.util.ArrayDeque<Object[]> EVENTS = new java.util.ArrayDeque<>();
    private static final Map<Long, String> lastRoute = new HashMap<>();
    private static final Map<Long, Long> lastQueueWarn = new HashMap<>();
    private static final Map<Long, String> knownPlayers = new HashMap<>();
    private static final long QUEUE_WARN_MS = 10_000;

    private static void addEvent(String text, int color) {
        String time = java.time.LocalTime.now().withNano(0).toString();
        synchronized (EVENTS) {
            EVENTS.addLast(new Object[] {time + " " + text, color});
            while (EVENTS.size() > 100) EVENTS.removeFirst();
        }
    }

    private static String routeLabel(SteamConnectionStatus status) {
        if (status == null || !status.isConnectionActive()) return "";
        if (status.isUsingRelay())
            return "Relay"
                    + (status.getRelayPop().isEmpty() ? "" : " " + status.getRelayPop());
        String remote = status.getRemoteAddress();
        String nic = steambridge.core.LocalRoute.interfaceFor(remote);
        return "P2P"
                + (remote.isEmpty() ? "" : " " + remote)
                + (nic.isEmpty() ? "" : " via " + nic);
    }

    /** turns roster changes into readable log lines */
    private void trackEvents(List<SteamServer.PlayerSnapshot> snaps) {
        java.util.Set<Long> present = new java.util.HashSet<>();
        long now = System.currentTimeMillis();
        for (SteamServer.PlayerSnapshot snap : snaps) {
            long id = snap.getSteamId();
            present.add(id);
            String name = snap.getSteamName();
            if (knownPlayers.put(id, name) == null) addEvent("+ " + name, 0xFFAAAAAA);
            SteamConnectionStatus status = snap.getConnectionStatus();
            String route = routeLabel(status);
            if (!route.isEmpty() && !route.equals(lastRoute.get(id))) {
                lastRoute.put(id, route);
                addEvent(name + ": " + route, 0xFFFFFFFF);
                if (steambridge.core.LocalRoute.looksLikeVpn(route))
                    addEvent("! " + name + ": traffic goes through a VPN interface", 0xFFFFFF55);
            }
            if (status != null && status.isConnectionActive()) {
                boolean full =
                        status.getQueueMicros()
                                        >= steambridge.core.TransportPolicy.MAX_QUEUE_MICROS
                                || status.getQueuedBytes()
                                        >= steambridge.core.TransportPolicy
                                                .MAX_PENDING_RELIABLE_BYTES;
                Long warned = lastQueueWarn.get(id);
                if (full && (warned == null || now - warned > QUEUE_WARN_MS)) {
                    lastQueueWarn.put(id, now);
                    addEvent(
                            "! "
                                    + name
                                    + ": send queue full "
                                    + status.getQueuedBytes() / 1024
                                    + " KiB / "
                                    + status.getQueueMicros() / 1000
                                    + " ms",
                            0xFFFF5555);
                } else if (!full && warned != null && now - warned > QUEUE_WARN_MS) {
                    lastQueueWarn.remove(id);
                    addEvent(name + ": queue back to normal", 0xFF55FF55);
                }
            }
        }
        for (java.util.Iterator<Map.Entry<Long, String>> it = knownPlayers.entrySet().iterator();
                it.hasNext(); ) {
            Map.Entry<Long, String> entry = it.next();
            if (!present.contains(entry.getKey())) {
                it.remove();
                lastRoute.remove(entry.getKey());
                lastQueueWarn.remove(entry.getKey());
                addEvent("- " + entry.getValue(), 0xFFAAAAAA);
            }
        }
    }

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
            trackEvents(cachedSnaps);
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

        this.addRenderableWidget(
                Button.builder(
                                Component.translatable("steambridge.gui.banned"),
                                b -> this.minecraft.setScreen(new GuiSteamBanList(this, server)))
                        .bounds(left, row2, BUTTON_W, 20)
                        .build());
        this.addRenderableWidget(
                Button.builder(
                                Component.translatable(diagnosticsKey),
                                b -> {
                                    diagnosticsKey =
                                            SteamManager.getInstance().saveDiagnostics()
                                                    ? "steambridge.gui.diagnostics_saved"
                                                    : "steambridge.gui.diagnostics_failed";
                                    b.setMessage(Component.translatable(diagnosticsKey));
                                    addEvent(
                                            I18n.get(diagnosticsKey),
                                            diagnosticsKey.endsWith("saved")
                                                    ? 0xFF55FF55
                                                    : 0xFFFF5555);
                                })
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

    private boolean hasLogPanel() {
        return this.width - ROW_W - 30 >= 160;
    }

    private int listLeft() {
        return hasLogPanel() ? this.width - ROW_W - 10 : this.width / 2 - ROW_W / 2;
    }

    private String fit(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) return text;
        return this.font.plainSubstrByWidth(text, maxWidth - this.font.width("...")) + "...";
    }

    private void drawLogPanel(GuiGraphicsExtractor g) {
        if (!hasLogPanel()) return;
        int x0 = 8, x1 = listLeft() - 14, y0 = listTop() - 2, y1 = listBottom();
        int w = x1 - x0 - 8;
        g.fill(x0, y0, x1, y1, 0x60000000);
        g.fill(x0, y0, x1, y0 + 1, 0x40FFFFFF);
        int x = x0 + 4, y = y0 + 4;
        g.text(this.font, I18n.get("steambridge.gui.log_title"), x, y, 0xFFFFFFFF);
        y += 13;

        SteamServer.PlayerSnapshot snap = selected();
        if (snap == null) {
            g.text(this.font, fit(I18n.get("steambridge.gui.log_select"), w), x, y, 0xFF808080);
            y += 11;
        } else {
            SteamConnectionStatus status = snap.getConnectionStatus();
            java.util.List<String> lines = new java.util.ArrayList<>();
            lines.add(snap.getSteamName());
            if (status == null || !status.isConnectionActive()) {
                lines.add("Route: " + (status == null ? "?" : status.describeState()));
            } else if (status.isUsingRelay()) {
                lines.add(
                        "Route: Steam Relay"
                                + (status.getRelayPop().isEmpty()
                                        ? ""
                                        : " (" + status.getRelayPop() + ")"));
            } else {
                String remote = status.getRemoteAddress();
                String nic = steambridge.core.LocalRoute.interfaceFor(remote);
                lines.add("Route: direct P2P");
                if (!remote.isEmpty()) lines.add("Peer: " + remote);
                lines.add("Interface: " + (nic.isEmpty() ? "?" : nic));
            }
            if (status != null && status.isConnectionActive()) {
                lines.add(
                        "Queue: "
                                + status.getQueuedBytes() / 1024
                                + " KiB / "
                                + status.getQueueMicros() / 1000
                                + " ms");
                lines.add("Ping now: " + status.getPingMs() + " ms");
            }
            for (String line : lines) {
                int color =
                        line.startsWith("Interface")
                                        && steambridge.core.LocalRoute.looksLikeVpn(line)
                                ? 0xFFFFFF55
                                : 0xFFC0C0C0;
                g.text(this.font, fit(line, w), x, y, color);
                y += 11;
            }
        }

        y += 3;
        g.fill(x0 + 2, y, x1 - 2, y + 1, 0x40FFFFFF);
        y += 4;
        java.util.List<Object[]> events;
        synchronized (EVENTS) {
            events = new java.util.ArrayList<>(EVENTS);
        }
        int maxLines = Math.max(0, (y1 - y - 2) / 10);
        if (events.isEmpty()) {
            g.text(this.font, I18n.get("steambridge.gui.log_empty"), x, y, 0xFF808080);
            return;
        }
        int from = Math.max(0, events.size() - maxLines);
        for (int i = from; i < events.size(); i++) {
            Object[] event = events.get(i);
            g.text(this.font, fit((String) event[0], w), x, y, (Integer) event[1]);
            y += 10;
        }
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
        int left = listLeft();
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
        drawLogPanel(g);
        g.centeredText(
                this.font, I18n.get("steambridge.gui.management"), this.width / 2, 12, 0xFFFFFFFF);

        if (server == null || !server.isRunning()) {
            g.centeredText(
                    this.font,
                    I18n.get("steambridge.gui.not_running"),
                    listLeft() + ROW_W / 2,
                    listTop() + 12,
                    0xFFFF5555);
            return;
        }

        List<SteamServer.PlayerSnapshot> snaps = snapshots();
        if (snaps.isEmpty()) {
            g.centeredText(
                    this.font,
                    I18n.get("steambridge.gui.no_players"),
                    listLeft() + ROW_W / 2,
                    listTop() + 12,
                    0xFFAAAAAA);
            return;
        }

        int left = listLeft();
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
            int textW = ROW_W - 40 - 48;
            g.text(this.font, fit(snap.getSteamName(), textW), textX, y + 6, 0xFFFFFFFF);
            g.text(this.font, fit(detail, textW), textX, y + 19, 0xFF808080);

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
