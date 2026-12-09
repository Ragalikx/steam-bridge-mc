package steambridge.ui;

import steambridge.core.LocalRoute;
import steambridge.core.SessionLog;
import steambridge.core.TransportPolicy;
import steambridge.steam.SteamConnectionStatus;
import steambridge.steam.SteamServerBase;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** steam session screen: roster on the right, details and event log on the left */
public final class SessionScreen extends ListScreen {
    public static final int B_INVITE = 1, B_KICK = 2, B_BAN = 3, B_BANS = 4, B_DIAG = 5, B_BACK = 6;

    private static final long REFRESH_MS = 1000L;
    private static final long INVITE_LABEL_MS = 3000L;
    private static final long QUEUE_WARN_MS = 10_000;
    private static final long PING_WARN_MS = 30_000;
    private static final int HIGH_PING_MS = 250;

    // survive reopening the screen
    private static String diagnosticsKey = "steambridge.gui.diagnostics";
    private static final Map<Long, String> lastRoute = new HashMap<>();
    private static final Map<Long, Long> lastQueueWarn = new HashMap<>();
    private static final Map<Long, Long> lastPingWarn = new HashMap<>();
    private static final Map<Long, Double> smoothedPing = new HashMap<>();
    private static List<String> cachedInterfaces = Collections.emptyList();
    private static long interfacesAt;

    private final Supplier<? extends SteamServerBase> serverSource;
    private SteamServerBase server;
    private List<SteamServerBase.PlayerSnapshot> snaps = Collections.emptyList();
    private long refreshedAt;
    private String rosterKey = "";
    private long selectedId;
    private String inviteKey = "steambridge.gui.invite";
    private long inviteAt;

    public SessionScreen(UiHost host, Supplier<? extends SteamServerBase> serverSource) {
        super(host);
        this.serverSource = serverSource;
        this.server = serverSource.get();
        refresh(true);
    }

    // -- data -----------------------------------------------------------------

    private boolean running() {
        return server != null && server.isRunning();
    }

    private void refresh(boolean force) {
        server = serverSource.get();
        if (!running()) {
            snaps = Collections.emptyList();
            return;
        }
        long now = System.currentTimeMillis();
        if (!force && now - refreshedAt < REFRESH_MS) return;
        refreshedAt = now;
        snaps = server.getPlayerSnapshots();
        for (SteamServerBase.PlayerSnapshot snap : snaps) {
            SteamConnectionStatus status = snap.getConnectionStatus();
            if (status == null || status.getPingMs() < 0) {
                smoothedPing.remove(snap.getSteamId());
                continue;
            }
            smoothedPing.merge(snap.getSteamId(), (double) status.getPingMs(), (old, fresh) -> old * 0.6 + fresh * 0.4);
        }
        track(now);
    }

    private String currentRosterKey() {
        if (!running()) return "stopped";
        StringBuilder key = new StringBuilder("r");
        for (SteamServerBase.PlayerSnapshot snap : snaps) key.append(',').append(snap.getSteamId());
        return key.toString();
    }

    private SteamServerBase.PlayerSnapshot selected() {
        for (SteamServerBase.PlayerSnapshot snap : snaps) if (snap.getSteamId() == selectedId) return snap;
        return null;
    }

    public static String routeLabel(SteamConnectionStatus status) {
        if (status == null || !status.isConnectionActive()) return "";
        if (status.isUsingRelay()) return "Relay" + (status.getRelayPop().isEmpty() ? "" : " " + status.getRelayPop());
        String remote = status.getRemoteAddress();
        String nic = LocalRoute.interfaceFor(remote);
        return "P2P" + (remote.isEmpty() ? "" : " " + remote) + (nic.isEmpty() ? "" : " via " + nic);
    }

    /** route, vpn, queue and ping changes go to the shared session log */
    private void track(long now) {
        Set<Long> present = new HashSet<>();
        for (SteamServerBase.PlayerSnapshot snap : snaps) {
            long id = snap.getSteamId();
            present.add(id);
            String name = snap.getSteamName();
            SteamConnectionStatus status = snap.getConnectionStatus();
            String route = routeLabel(status);
            if (!route.isEmpty() && !route.equals(lastRoute.get(id))) {
                lastRoute.put(id, route);
                if (route.startsWith("P2P")) SessionLog.add(SessionLog.Level.INFO, "steambridge.log.route", name, route);
                if (LocalRoute.looksLikeVpn(route)) SessionLog.add(SessionLog.Level.WARN, "steambridge.log.vpn", name);
            }
            if (status == null || !status.isConnectionActive()) continue;
            boolean full =
                    status.getQueueMicros() >= TransportPolicy.MAX_QUEUE_MICROS
                            || status.getQueuedBytes() >= TransportPolicy.MAX_PENDING_RELIABLE_BYTES;
            Long warned = lastQueueWarn.get(id);
            if (full && (warned == null || now - warned > QUEUE_WARN_MS)) {
                lastQueueWarn.put(id, now);
                SessionLog.add(SessionLog.Level.ERROR, "steambridge.log.queue_full", name,
                        status.getQueuedBytes() / 1024, status.getQueueMicros() / 1000);
            } else if (!full && warned != null && now - warned > QUEUE_WARN_MS) {
                lastQueueWarn.remove(id);
                SessionLog.add(SessionLog.Level.GOOD, "steambridge.log.queue_ok", name);
            }
            Double ping = smoothedPing.get(id);
            Long pingWarned = lastPingWarn.get(id);
            if (ping != null && ping >= HIGH_PING_MS && (pingWarned == null || now - pingWarned > PING_WARN_MS)) {
                lastPingWarn.put(id, now);
                SessionLog.add(SessionLog.Level.WARN, "steambridge.log.high_ping", name, Math.round(ping));
            }
        }
        lastRoute.keySet().retainAll(present);
        lastQueueWarn.keySet().retainAll(present);
        lastPingWarn.keySet().retainAll(present);
        smoothedPing.keySet().retainAll(present);
    }

    // -- list screen ------------------------------------------------------------

    @Override
    protected String title() {
        return host.tr("steambridge.gui.management");
    }

    @Override
    protected int rowCount() {
        return snaps.size();
    }

    @Override
    protected boolean isSelected(int row) {
        return snaps.get(row).getSteamId() == selectedId;
    }

    @Override
    protected void select(int row) {
        selectedId = snaps.get(row).getSteamId();
    }

    @Override
    protected String emptyText() {
        return host.tr(running() ? "steambridge.gui.no_players" : "steambridge.gui.not_running");
    }

    @Override
    protected boolean wantsSidePanel() {
        return true;
    }

    @Override
    protected boolean update() {
        boolean rebuild = false;
        if (!"steambridge.gui.invite".equals(inviteKey) && System.currentTimeMillis() - inviteAt > INVITE_LABEL_MS) {
            inviteKey = "steambridge.gui.invite";
            rebuild = true;
        }
        refresh(false);
        String key = currentRosterKey();
        if (!key.equals(rosterKey)) {
            rosterKey = key;
            if (selected() == null) selectedId = 0L;
            rebuild = true;
        }
        return rebuild;
    }

    @Override
    protected UiButton[] buttonSlots(int[] xs, int row1, int row2) {
        boolean picked = running() && selected() != null;
        return new UiButton[] {
            button(B_INVITE, inviteKey, xs[0], row1, true),
            button(B_KICK, "steambridge.gui.kick", xs[1], row1, picked),
            button(B_BAN, "steambridge.gui.ban", xs[2], row1, picked),
            button(B_BANS, "steambridge.gui.banned", xs[0], row2, true),
            button(B_DIAG, diagnosticsKey, xs[1], row2, true),
            button(B_BACK, "gui.back", xs[2], row2, true)
        };
    }

    @Override
    public void press(int id) {
        SteamServerBase.PlayerSnapshot snap = selected();
        switch (id) {
            case B_INVITE:
                host.openFriendPicker(friend -> {
                    inviteKey = host.inviteFriend(friend) ? "steambridge.gui.invite_sent" : "steambridge.gui.invite_failed";
                    inviteAt = System.currentTimeMillis();
                    requestRebuild();
                });
                break;
            case B_KICK:
            case B_BAN:
                if (running() && snap != null) {
                    if (id == B_KICK) server.kickPlayer(snap.getSteamId());
                    else server.banPlayer(snap.getSteamId());
                    selectedId = 0L;
                    refresh(true);
                }
                break;
            case B_BANS:
                host.openBanList();
                break;
            case B_DIAG:
                boolean saved = host.saveDiagnostics();
                diagnosticsKey = saved ? "steambridge.gui.diagnostics_saved" : "steambridge.gui.diagnostics_failed";
                SessionLog.add(saved ? SessionLog.Level.GOOD : SessionLog.Level.ERROR,
                        saved ? "steambridge.log.diag_saved" : "steambridge.log.diag_failed");
                break;
            case B_BACK:
                host.back();
                return;
            default:
                return;
        }
        requestRebuild();
    }

    // -- rows -------------------------------------------------------------------

    static int pingColor(double ping) {
        if (ping < 80) return 0xFF55FF55;
        if (ping < 150) return 0xFFFFFF55;
        if (ping < 300) return 0xFFFFAA00;
        return 0xFFFF5555;
    }

    static int pingBars(double ping) {
        if (ping < 80) return 4;
        if (ping < 150) return 3;
        if (ping < 300) return 2;
        return 1;
    }

    @Override
    protected void drawRow(UiCanvas c, int row, int left, int y, boolean hover) {
        SteamServerBase.PlayerSnapshot snap = snaps.get(row);
        avatar(c, snap.getSteamId(), left + 2, y + 1);
        SteamConnectionStatus status = snap.getConnectionStatus();
        boolean active = status != null && status.isConnectionActive();
        String route = !active
                ? host.tr("steambridge.gui.conn_pending")
                : host.tr(status.isUsingRelay() ? "steambridge.gui.conn_relay" : "steambridge.gui.conn_p2p");
        String detail = snap.getMinecraftName().isEmpty() ? route : snap.getMinecraftName() + " · " + route;
        int textX = left + 40, textW = ROW_W - 40 - 48;
        c.text(c.fit(snap.getSteamName(), textW), textX, y + 6, 0xFFFFFFFF);
        c.text(c.fit(detail, textW), textX, y + 19, 0xFF808080);
        Double ping = smoothedPing.get(snap.getSteamId());
        int right = left + ROW_W - 4;
        if (active && ping != null) {
            int color = pingColor(ping);
            int bars = pingBars(ping);
            for (int b = 0; b < 4; b++) {
                int barH = 2 + b * 2;
                int bx = right - 16 + b * 4;
                c.fill(bx, y + 14 - barH, bx + 3, y + 14, b < bars ? color : 0xFF404040);
            }
            String ms = Math.round(ping) + " ms";
            c.text(ms, right - c.textWidth(ms), y + 19, color);
        } else {
            String dots = "· · ·";
            c.text(dots, right - c.textWidth(dots), y + 10, 0xFF808080);
        }
    }

    // -- side panel -------------------------------------------------------------

    static int levelColor(SessionLog.Level level) {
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

    private Object[] localized(Object[] args) {
        Object[] out = new Object[args.length];
        for (int i = 0; i < args.length; i++)
            out[i] = args[i] instanceof String && ((String) args[i]).startsWith("steambridge.")
                    ? host.tr((String) args[i])
                    : args[i];
        return out;
    }

    private static String routeKey(SteamServerBase.TransportMode mode) {
        switch (mode) {
            case P2P_ONLY:
                return "steambridge.gui.route_p2p";
            case RELAY_ONLY:
                return "steambridge.gui.route_relay";
            default:
                return "steambridge.gui.route_auto";
        }
    }

    /** up, non loopback ipv4 interfaces of this pc, refreshed every 10s */
    static List<String> localInterfaces() {
        long now = System.currentTimeMillis();
        if (now - interfacesAt < 10_000) return cachedInterfaces;
        interfacesAt = now;
        List<String> result = new ArrayList<>();
        try {
            for (java.net.NetworkInterface nic : Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback()) continue;
                for (java.net.InetAddress address : Collections.list(nic.getInetAddresses()))
                    if (address instanceof java.net.Inet4Address) result.add(nic.getName() + " " + address.getHostAddress());
            }
        } catch (Exception ignored) {
        }
        cachedInterfaces = result;
        return result;
    }

    @Override
    protected void drawSidePanel(UiCanvas c, int x0, int y0, int x1, int y1) {
        int w = x1 - x0 - 8, x = x0 + 4;
        c.fill(x0, y0, x1, y1, 0x50000000);
        List<Object[]> lines = new ArrayList<>();
        SteamServerBase.PlayerSnapshot snap = selected();
        String header;
        if (snap == null) {
            header = host.tr("steambridge.gui.panel_session");
            if (running()) {
                lines.add(new Object[] {
                    host.tr(server.getAccessPolicy() == SteamServerBase.AccessPolicy.EVERYONE
                                    ? "steambridge.gui.access_everyone"
                                    : "steambridge.gui.access_friends")
                            + ", " + host.tr(routeKey(server.getTransportMode())),
                    0xFFC0C0C0});
            }
            for (String nic : localInterfaces()) {
                boolean vpn = LocalRoute.looksLikeVpn(nic);
                lines.add(new Object[] {(vpn ? "! " : "") + nic + (vpn ? " (VPN)" : ""), vpn ? 0xFFFFFF55 : 0xFF909090});
            }
        } else {
            header = snap.getSteamName();
            SteamConnectionStatus status = snap.getConnectionStatus();
            if (!snap.getMinecraftName().isEmpty())
                lines.add(new Object[] {host.tr("steambridge.gui.panel_ingame", snap.getMinecraftName()), 0xFFC0C0C0});
            if (status == null || !status.isConnectionActive()) {
                lines.add(new Object[] {host.tr("steambridge.gui.conn_pending"), 0xFF909090});
            } else if (status.isUsingRelay()) {
                lines.add(new Object[] {host.tr("steambridge.gui.panel_relay",
                        status.getRelayPop().isEmpty() ? "?" : status.getRelayPop()), 0xFFFFFF55});
            } else {
                String remote = status.getRemoteAddress();
                String nic = LocalRoute.interfaceFor(remote);
                lines.add(new Object[] {host.tr("steambridge.gui.panel_direct", remote.isEmpty() ? "?" : remote), 0xFF55FF55});
                lines.add(new Object[] {host.tr("steambridge.gui.panel_nic", nic.isEmpty() ? "?" : nic),
                        LocalRoute.looksLikeVpn(nic) ? 0xFFFFFF55 : 0xFFC0C0C0});
            }
            if (status != null && status.isConnectionActive()) {
                boolean full = status.getQueueMicros() >= TransportPolicy.MAX_QUEUE_MICROS;
                lines.add(new Object[] {host.tr("steambridge.gui.panel_queue",
                        status.getQueuedBytes() / 1024, status.getQueueMicros() / 1000), full ? 0xFFFF5555 : 0xFFC0C0C0});
            }
        }
        int y = sectionHeader(c, c.fit(header, w), x0, x1, y0 + 5);
        for (Object[] line : lines) {
            c.text(c.fit((String) line[0], w), x, y, (Integer) line[1]);
            y += 11;
        }
        y = sectionHeader(c, host.tr("steambridge.gui.panel_events"), x0, x1, y + 4);
        List<SessionLog.Entry> events = SessionLog.snapshot();
        if (events.isEmpty()) {
            c.text(host.tr("steambridge.gui.log_empty"), x, y, 0xFF808080);
            return;
        }
        java.text.SimpleDateFormat clock = new java.text.SimpleDateFormat("HH:mm");
        int timeW = c.textWidth("00:00") + 4;
        int maxLines = Math.max(0, (y1 - y - 2) / 10);
        ArrayDeque<Object[]> rows = new ArrayDeque<>();
        for (int i = events.size() - 1; i >= 0 && rows.size() < maxLines; i--) {
            SessionLog.Entry event = events.get(i);
            String text = host.tr(event.key, localized(event.args)) + (event.count > 1 ? " ×" + event.count : "");
            List<String> wrapped = c.wrap(text, Math.max(40, w - timeW));
            for (int line = wrapped.size() - 1; line >= 0 && rows.size() < maxLines; line--)
                rows.addFirst(new Object[] {line == 0 ? clock.format(new java.util.Date(event.at)) : "",
                        wrapped.get(line), levelColor(event.level)});
        }
        for (Object[] row : rows) {
            if (!((String) row[0]).isEmpty()) c.text((String) row[0], x, y, 0xFF707070);
            c.text((String) row[1], x + timeW, y, (Integer) row[2]);
            y += 10;
        }
    }
}
