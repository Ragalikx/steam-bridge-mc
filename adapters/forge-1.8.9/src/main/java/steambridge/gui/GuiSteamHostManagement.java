/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;

import steambridge.core.SessionLog;
import steambridge.steam.SteamConnectionStatus;
import steambridge.steam.SteamManager;
import steambridge.steam.SteamServer;
import steambridge.steam.SteamSocial;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Steam session roster laid out like the vanilla server list, details and events on the left. */
public class GuiSteamHostManagement extends GuiScreen {
    private static final int HEADER_H = 33;
    private static final int FOOTER_H = 60;
    private static final int ROW_H = 36;
    private static final int ROW_W = 305;
    private static final int BUTTON_W = 100;
    private static final long SNAPSHOT_REFRESH_INTERVAL_MS = 1000L;
    private static final int B_INVITE = 1, B_KICK = 2, B_BAN = 3, B_BANS = 4, B_DIAG = 5, B_BACK = 6;

    private final GuiScreen parent;
    private SteamServer server;
    private String inviteStatus = "steambridge.gui.invite";
    private long inviteStatusAt;
    private String snapshotKey = "";
    private long selectedId;
    private int scroll;
    private GuiButton kick;
    private GuiButton ban;
    private static String diagnosticsKey = "steambridge.gui.diagnostics";
    private static final Map<Long, String> lastRoute = new HashMap<>();
    private static final Map<Long, Long> lastQueueWarn = new HashMap<>();
    private static final Map<Long, Long> lastPingWarn = new HashMap<>();
    private static final long QUEUE_WARN_MS = 10_000;
    private static final long PING_WARN_MS = 30_000;
    private static final int HIGH_PING_MS = 250;
    private static List<String> cachedInterfaces = java.util.Collections.emptyList();
    private static long interfacesAt;

    private List<SteamServer.PlayerSnapshot> cachedSnaps = java.util.Collections.emptyList();
    private long lastSnapRefreshMs = 0L;
    private final Map<Long, Double> smoothedPing = new HashMap<>();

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
    private void trackEvents(List<SteamServer.PlayerSnapshot> snaps) {
        long now = System.currentTimeMillis();
        java.util.Set<Long> present = new java.util.HashSet<>();
        for (SteamServer.PlayerSnapshot snap : snaps) {
            long id = snap.getSteamId();
            present.add(id);
            String name = snap.getSteamName();
            SteamConnectionStatus status = snap.getConnectionStatus();
            String route = routeLabel(status);
            if (!route.isEmpty() && !route.equals(lastRoute.get(id))) {
                lastRoute.put(id, route);
                if (route.startsWith("P2P"))
                    SessionLog.add(SessionLog.Level.INFO, "steambridge.log.route", name, route);
                if (steambridge.core.LocalRoute.looksLikeVpn(route))
                    SessionLog.add(SessionLog.Level.WARN, "steambridge.log.vpn", name);
            }
            if (status == null || !status.isConnectionActive()) continue;
            boolean full =
                    status.getQueueMicros() >= steambridge.core.TransportPolicy.MAX_QUEUE_MICROS
                            || status.getQueuedBytes()
                                    >= steambridge.core.TransportPolicy.MAX_PENDING_RELIABLE_BYTES;
            Long warned = lastQueueWarn.get(id);
            if (full && (warned == null || now - warned > QUEUE_WARN_MS)) {
                lastQueueWarn.put(id, now);
                SessionLog.add(
                        SessionLog.Level.ERROR,
                        "steambridge.log.queue_full",
                        name,
                        status.getQueuedBytes() / 1024,
                        status.getQueueMicros() / 1000);
            } else if (!full && warned != null && now - warned > QUEUE_WARN_MS) {
                lastQueueWarn.remove(id);
                SessionLog.add(SessionLog.Level.GOOD, "steambridge.log.queue_ok", name);
            }
            Double ping = smoothedPing.get(id);
            Long pingWarned = lastPingWarn.get(id);
            if (ping != null
                    && ping >= HIGH_PING_MS
                    && (pingWarned == null || now - pingWarned > PING_WARN_MS)) {
                lastPingWarn.put(id, now);
                SessionLog.add(
                        SessionLog.Level.WARN, "steambridge.log.high_ping", name, Math.round(ping));
            }
        }
        lastRoute.keySet().retainAll(present);
        lastQueueWarn.keySet().retainAll(present);
        lastPingWarn.keySet().retainAll(present);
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
    private static Object[] localized(Object[] args) {
        Object[] out = new Object[args.length];
        for (int i = 0; i < args.length; i++)
            out[i] =
                    args[i] instanceof String && ((String) args[i]).startsWith("steambridge.")
                            ? I18n.format((String) args[i])
                            : args[i];
        return out;
    }
    private static String routeKey(SteamServer.TransportMode mode) {
        switch (mode) {
            case P2P_ONLY:
                return "steambridge.gui.route_p2p";
            case RELAY_ONLY:
                return "steambridge.gui.route_relay";
            default:
                return "steambridge.gui.route_auto";
        }
    }
    private static int levelColor(SessionLog.Level level) {
        switch (level) {
            case GOOD:
                return 0xFF55FF55;
            case WARN:
                return 0xFFFFFF55;
            case ERROR:
                return 0xFFFF5555;
            default:
                return 0xFFD0D0D0;
        }
    }
    private static List<String> localInterfaces() {
        long now = System.currentTimeMillis();
        if (now - interfacesAt < 10_000) return cachedInterfaces;
        interfacesAt = now;
        List<String> result = new java.util.ArrayList<>();
        try {
            for (java.net.NetworkInterface nic :
                    java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback()) continue;
                for (java.net.InetAddress address : java.util.Collections.list(nic.getInetAddresses()))
                    if (address instanceof java.net.Inet4Address)
                        result.add(nic.getName() + " " + address.getHostAddress());
            }
        } catch (Exception ignored) {
        }
        cachedInterfaces = result;
        return result;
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

    public GuiSteamHostManagement(GuiScreen parent) {
        this.parent = parent;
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

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void initGui() {
        this.server = SteamManager.getInstance().getActiveServer();
        snapshotKey = rosterKey(snapshots());
        this.buttonList.clear();
        int left = this.width / 2 - (BUTTON_W * 3 + 8) / 2;
        int row1 = this.height - 52;
        int row2 = this.height - 28;
        this.buttonList.add(new GuiButton(B_INVITE, left, row1, BUTTON_W, 20, I18n.format(inviteStatus)));
        kick = new GuiButton(B_KICK, left + BUTTON_W + 4, row1, BUTTON_W, 20, I18n.format("steambridge.gui.kick"));
        ban = new GuiButton(B_BAN, left + (BUTTON_W + 4) * 2, row1, BUTTON_W, 20, I18n.format("steambridge.gui.ban"));
        this.buttonList.add(kick);
        this.buttonList.add(ban);
        this.buttonList.add(new GuiButton(B_BANS, left, row2, BUTTON_W, 20, I18n.format("steambridge.gui.banned")));
        this.buttonList.add(new GuiButton(B_DIAG, left + BUTTON_W + 4, row2, BUTTON_W, 20, I18n.format(diagnosticsKey)));
        this.buttonList.add(new GuiButton(B_BACK, left + (BUTTON_W + 4) * 2, row2, BUTTON_W, 20, I18n.format("gui.back")));
        updateActionButtons();
    }

    private void updateActionButtons() {
        boolean hasSelection = server != null && server.isRunning() && selected() != null;
        if (kick != null) kick.enabled = hasSelection;
        if (ban != null) ban.enabled = hasSelection;
    }

    @Override
    protected void actionPerformed(GuiButton button) throws IOException {
        SteamServer.PlayerSnapshot snap = selected();
        switch (button.id) {
            case B_INVITE:
                chooseInviteFriend();
                break;
            case B_KICK:
                if (server != null && snap != null) {
                    server.kickPlayer(snap.getSteamId());
                    lastSnapRefreshMs = 0L;
                    selectedId = 0L;
                    initGui();
                }
                break;
            case B_BAN:
                if (server != null && snap != null) {
                    server.banPlayer(snap.getSteamId());
                    lastSnapRefreshMs = 0L;
                    selectedId = 0L;
                    initGui();
                }
                break;
            case B_BANS:
                this.mc.displayGuiScreen(new GuiSteamBanList(this, server));
                break;
            case B_DIAG:
                diagnosticsKey =
                        SteamManager.getInstance().saveDiagnostics()
                                ? "steambridge.gui.diagnostics_saved"
                                : "steambridge.gui.diagnostics_failed";
                button.displayString = I18n.format(diagnosticsKey);
                SessionLog.add(
                        diagnosticsKey.endsWith("saved") ? SessionLog.Level.GOOD : SessionLog.Level.ERROR,
                        diagnosticsKey.endsWith("saved") ? "steambridge.log.diag_saved" : "steambridge.log.diag_failed");
                break;
            case B_BACK:
                this.mc.displayGuiScreen(parent);
                break;
            default:
                break;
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
                if (selected() == null) selectedId = 0L;
                initGui();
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

    private int visibleRows() {
        return Math.max(1, (listBottom() - listTop()) / ROW_H);
    }

    private String fit(String text, int maxWidth) {
        if (this.fontRendererObj.getStringWidth(text) <= maxWidth) return text;
        return this.fontRendererObj.trimStringToWidth(text, maxWidth - this.fontRendererObj.getStringWidth("...")) + "...";
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = org.lwjgl.input.Mouse.getEventDWheel();
        if (wheel != 0) {
            int max = Math.max(0, cachedSnaps.size() - visibleRows());
            scroll = Math.max(0, Math.min(max, scroll + (wheel > 0 ? -1 : 1)));
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (mouseButton != 0) return;
        int left = listLeft();
        if (mouseX < left || mouseX > left + ROW_W || mouseY < listTop()) return;
        int row = (mouseY - listTop()) / ROW_H;
        if (row >= visibleRows()) return;
        int index = scroll + row;
        if (index < 0 || index >= cachedSnaps.size()) return;
        selectedId = cachedSnaps.get(index).getSteamId();
        updateActionButtons();
    }

    private int sectionHeader(String title, int x0, int x1, int y) {
        this.drawCenteredString(this.fontRendererObj, title, (x0 + x1) / 2, y, 0xFFFFFF);
        int w = this.fontRendererObj.getStringWidth(title);
        drawRect((x0 + x1) / 2 - w / 2, y + 10, (x0 + x1) / 2 + w / 2, y + 11, 0xFFFFFFFF);
        return y + 15;
    }

    private void drawLogPanel() {
        if (!hasLogPanel()) return;
        int x0 = 8, x1 = listLeft() - 14, y0 = listTop() - 2, y1 = listBottom();
        int w = x1 - x0 - 8;
        int x = x0 + 4;
        drawRect(x0, y0, x1, y1, 0x50000000);

        SteamServer.PlayerSnapshot snap = selected();
        List<Object[]> lines = new ArrayList<>();
        String header;
        if (snap == null) {
            header = I18n.format("steambridge.gui.panel_session");
            if (server != null && server.isRunning()) {
                lines.add(new Object[] {
                    I18n.format(server.getAccessPolicy() == SteamServer.AccessPolicy.EVERYONE
                                    ? "steambridge.gui.access_everyone"
                                    : "steambridge.gui.access_friends")
                            + ", " + I18n.format(routeKey(server.getTransportMode())),
                    0xC0C0C0});
            }
            for (String nic : localInterfaces()) {
                boolean vpn = steambridge.core.LocalRoute.looksLikeVpn(nic);
                lines.add(new Object[] {(vpn ? "! " : "") + nic + (vpn ? " (VPN)" : ""), vpn ? 0xFFFF55 : 0x909090});
            }
        } else {
            header = snap.getSteamName();
            SteamConnectionStatus status = snap.getConnectionStatus();
            if (!snap.getMinecraftName().isEmpty())
                lines.add(new Object[] {I18n.format("steambridge.gui.panel_ingame", snap.getMinecraftName()), 0xC0C0C0});
            if (status == null || !status.isConnectionActive()) {
                lines.add(new Object[] {I18n.format("steambridge.gui.conn_pending"), 0x909090});
            } else if (status.isUsingRelay()) {
                lines.add(new Object[] {I18n.format("steambridge.gui.panel_relay",
                        status.getRelayPop().isEmpty() ? "?" : status.getRelayPop()), 0xFFFF55});
            } else {
                String remote = status.getRemoteAddress();
                String nic = steambridge.core.LocalRoute.interfaceFor(remote);
                lines.add(new Object[] {I18n.format("steambridge.gui.panel_direct", remote.isEmpty() ? "?" : remote), 0x55FF55});
                lines.add(new Object[] {I18n.format("steambridge.gui.panel_nic", nic.isEmpty() ? "?" : nic),
                        steambridge.core.LocalRoute.looksLikeVpn(nic) ? 0xFFFF55 : 0xC0C0C0});
            }
            if (status != null && status.isConnectionActive()) {
                boolean full = status.getQueueMicros() >= steambridge.core.TransportPolicy.MAX_QUEUE_MICROS;
                lines.add(new Object[] {I18n.format("steambridge.gui.panel_queue",
                        status.getQueuedBytes() / 1024, status.getQueueMicros() / 1000), full ? 0xFF5555 : 0xC0C0C0});
            }
        }

        int y = sectionHeader(fit(header, w), x0, x1, y0 + 5);
        for (Object[] line : lines) {
            this.drawString(this.fontRendererObj, fit((String) line[0], w), x, y, (Integer) line[1]);
            y += 11;
        }
        y += 4;
        y = sectionHeader(I18n.format("steambridge.gui.panel_events"), x0, x1, y);
        List<SessionLog.Entry> events = SessionLog.snapshot();
        if (events.isEmpty()) {
            this.drawString(this.fontRendererObj, I18n.format("steambridge.gui.log_empty"), x, y, 0x808080);
            return;
        }
        java.text.SimpleDateFormat clock = new java.text.SimpleDateFormat("HH:mm");
        int timeW = this.fontRendererObj.getStringWidth("00:00") + 4;
        int maxLines = Math.max(0, (y1 - y - 2) / 10);
        java.util.ArrayDeque<Object[]> rows = new java.util.ArrayDeque<>();
        for (int i = events.size() - 1; i >= 0 && rows.size() < maxLines; i--) {
            SessionLog.Entry event = events.get(i);
            String text = I18n.format(event.key, localized(event.args)) + (event.count > 1 ? " x" + event.count : "");
            List<String> wrapped = this.fontRendererObj.listFormattedStringToWidth(text, Math.max(40, w - timeW));
            for (int line = wrapped.size() - 1; line >= 0 && rows.size() < maxLines; line--)
                rows.addFirst(new Object[] {line == 0 ? clock.format(new java.util.Date(event.at)) : "",
                        wrapped.get(line), levelColor(event.level) & 0xFFFFFF});
        }
        for (Object[] row : rows) {
            if (!((String) row[0]).isEmpty()) this.drawString(this.fontRendererObj, (String) row[0], x, y, 0x707070);
            this.drawString(this.fontRendererObj, (String) row[1], x + timeW, y, (Integer) row[2]);
            y += 10;
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();
        drawRect(0, 0, this.width, HEADER_H, 0x40000000);
        drawRect(0, HEADER_H, this.width, HEADER_H + 1, 0x60FFFFFF);
        drawRect(0, this.height - FOOTER_H - 1, this.width, this.height - FOOTER_H, 0x60FFFFFF);
        drawRect(0, this.height - FOOTER_H, this.width, this.height, 0x40000000);
        drawRect(0, HEADER_H + 1, this.width, this.height - FOOTER_H - 1, 0x80000000);
        this.drawCenteredString(this.fontRendererObj, I18n.format("steambridge.gui.management"), this.width / 2, 12, 0xFFFFFF);
        drawLogPanel();

        if (server == null || !server.isRunning()) {
            this.drawCenteredString(this.fontRendererObj, I18n.format("steambridge.gui.not_running"), listLeft() + ROW_W / 2, listTop() + 12, 0xFF5555);
        } else {
            List<SteamServer.PlayerSnapshot> snaps = snapshots();
            if (snaps.isEmpty()) {
                this.drawCenteredString(this.fontRendererObj, I18n.format("steambridge.gui.no_players"), listLeft() + ROW_W / 2, listTop() + 12, 0xAAAAAA);
            }
            int left = listLeft();
            int rows = Math.min(visibleRows(), snaps.size() - scroll);
            for (int i = 0; i < rows; i++) {
                SteamServer.PlayerSnapshot snap = snaps.get(scroll + i);
                int y = listTop() + i * ROW_H;
                if (snap.getSteamId() == selectedId) {
                    drawRect(left - 2, y - 2, left + ROW_W + 2, y + ROW_H - 2, 0xFFFFFFFF);
                    drawRect(left - 1, y - 1, left + ROW_W + 1, y + ROW_H - 3, 0xFF000000);
                } else if (mouseX >= left && mouseX <= left + ROW_W && mouseY >= y && mouseY < y + ROW_H - 2) {
                    drawRect(left - 1, y - 1, left + ROW_W + 1, y + ROW_H - 3, 0x30FFFFFF);
                }
                String avatar = SteamSocial.ProfileCache.get().getAvatarTexture(snap.getSteamId());
                if (avatar != null && !avatar.isEmpty()) {
                    this.mc.getTextureManager().bindTexture(new net.minecraft.util.ResourceLocation(avatar));
                    net.minecraft.client.renderer.GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
                    net.minecraft.client.gui.Gui.drawModalRectWithCustomSizedTexture(left + 2, y + 1, 0, 0, 32, 32, 32, 32);
                } else {
                    drawRect(left + 2, y + 1, left + 34, y + 33, 0xFF3A3A3A);
                }
                SteamConnectionStatus status = snap.getConnectionStatus();
                boolean active = status != null && status.isConnectionActive();
                String route = !active
                        ? I18n.format("steambridge.gui.conn_pending")
                        : I18n.format(status.isUsingRelay() ? "steambridge.gui.conn_relay" : "steambridge.gui.conn_p2p");
                String detail = snap.getMinecraftName().isEmpty() ? route : snap.getMinecraftName() + " - " + route;
                int textX = left + 40;
                int textW = ROW_W - 40 - 48;
                this.drawString(this.fontRendererObj, fit(snap.getSteamName(), textW), textX, y + 6, 0xFFFFFF);
                this.drawString(this.fontRendererObj, fit(detail, textW), textX, y + 19, 0x808080);
                Double ping = smoothedPing.get(snap.getSteamId());
                int right = left + ROW_W - 4;
                if (active && ping != null) {
                    int color = pingColor(ping);
                    int bars = pingBars(ping);
                    for (int b = 0; b < 4; b++) {
                        int barH = 2 + b * 2;
                        int bx = right - 16 + b * 4;
                        drawRect(bx, y + 14 - barH, bx + 3, y + 14, b < bars ? color : 0xFF404040);
                    }
                    String ms = Math.round(ping) + " ms";
                    this.drawString(this.fontRendererObj, ms, right - this.fontRendererObj.getStringWidth(ms), y + 19, color & 0xFFFFFF);
                } else {
                    this.drawString(this.fontRendererObj, "...", right - this.fontRendererObj.getStringWidth("..."), y + 10, 0x808080);
                }
            }
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == 1) {
            this.mc.displayGuiScreen(parent);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }
}
