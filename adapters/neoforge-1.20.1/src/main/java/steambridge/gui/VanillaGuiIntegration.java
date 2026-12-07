/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DirectJoinServerScreen;
import net.minecraft.client.gui.screens.EditServerScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.HttpUtil;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import steambridge.SteamAppIdHelper;
import steambridge.SteamBridgeMod;
import steambridge.core.LogLimiter;
import steambridge.core.ProblemLog;
import steambridge.steam.HostAuth;
import steambridge.steam.SteamClient;
import steambridge.steam.SteamManager;
import steambridge.steam.SteamServer;
import steambridge.steam.SteamSocial;

/** Injects Steam Bridge controls into vanilla multiplayer/LAN screens. */
@Mod.EventBusSubscriber(value = Dist.CLIENT, modid = SteamBridgeMod.MODID)
public final class VanillaGuiIntegration {
    public static void acceptSteamInvite(long host) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        SteamManager manager = SteamManager.getInstance();
        Object generation = manager.inviteGeneration();
        mc.execute(
                () -> {
                    if (!manager.isInviteGeneration(generation)) return;
                    if (!(mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen)
                            && !(mc.screen
                                    instanceof
                                    net.minecraft.client.gui.screens.multiplayer
                                            .JoinMultiplayerScreen)) {
                        steambridge.core.ProblemLog.warn(
                                SteamBridgeMod.LOG,
                                LOG_LIMITER,
                                "invite-menu",
                                "Return to the main or multiplayer menu before accepting a Steam"
                                    + " invitation");
                        return;
                    }
                    if (mc.level != null
                            || (manager.getActiveClient() != null
                                    && manager.getActiveClient().isAlive())
                            || (manager.getActiveServer() != null
                                    && manager.getActiveServer().isRunning())
                            || mc.screen instanceof GuiSteamConnecting) {
                        steambridge.core.ProblemLog.warn(
                                SteamBridgeMod.LOG,
                                LOG_LIMITER,
                                "invite-busy",
                                "Steam invitation ignored while a game or connection is active");
                        return;
                    }
                    mc.setScreen(beginSteamConnect(mc.screen, Long.toString(host)));
                });
    }

    private static final LogLimiter LOG_LIMITER = new LogLimiter(32, 30_000);

    private VanillaGuiIntegration() {}

    /**
     * Transport route the host will start with, cycled by the button on the Share-to-LAN screen.
     */
    static SteamServer.TransportMode pendingTransportMode = SteamServer.TransportMode.AUTO;

    /** Access policy (Friends/Everyone), toggled by the button on the Share-to-LAN screen. */
    static SteamServer.AccessPolicy pendingAccessPolicy = SteamServer.AccessPolicy.FRIENDS_ONLY;

    /** Pending SteamID to inject when the parent screen re-initializes. */
    static String pendingSteamId = null;

    /** Pending server name to restore in EditServerScreen after picking a friend. */
    static String pendingServerName = null;

    // -- Steam-ID helpers ------------------------------------------------------

    private static boolean isSteamServerId(String ip) {
        return steambridge.core.SteamAddress.parse(ip) != 0L;
    }

    private static String extractSteamId(String ip) {
        String host = ip.trim();
        int colon = host.indexOf(':');
        return colon >= 0 ? host.substring(0, colon) : host;
    }

    // -- Vanilla fields -------------------------------------------------------

    private static EditBox findIpEditBox(Screen gui) {
        return GuiFields.read(
                gui instanceof EditServerScreen ? GuiFields.EDITOR_IP : GuiFields.DIRECT_IP, gui);
    }

    private static EditBox findNameEditBox(Screen gui) {
        return gui instanceof EditServerScreen ? GuiFields.read(GuiFields.EDITOR_NAME, gui) : null;
    }

    // -- Vanilla-button lookup by message --------------------------------------

    private static Button findButtonByMessage(ScreenEvent.Init event, String translationKey) {
        String want = I18n.get(translationKey);
        for (GuiEventListener l : event.getListenersList()) {
            if (l instanceof Button b && b.getMessage().getString().equals(want)) {
                return b;
            }
        }
        return null;
    }

    /**
     * Wraps a live {@link Button}'s {@code onPress} callback in place (found via type-based
     * reflection ({@code Button} has exactly one field of type {@code Button.OnPress}). This lets
     * us intercept a vanilla button's action without touching its position/active/visible state,
     * which vanilla continues to manage normally (e.g. "Join Server" being disabled until a
     * server-list entry is selected).
     */
    private static void wrapOnPress(
            Button button, java.util.function.Function<Button.OnPress, Button.OnPress> wrapper) {
        try {
            Button.OnPress original = GuiFields.BUTTON_PRESS.get(button);
            GuiFields.BUTTON_PRESS.set(button, wrapper.apply(original));
        } catch (RuntimeException failure) {
            ProblemLog.warn(
                    SteamBridgeMod.LOG,
                    LOG_LIMITER,
                    "VanillaGuiIntegration-warn-1",
                    "Failed to wrap button onPress",
                    failure);
        }
    }

    /**
     * Called from {@code ConnectScreenMixin} (remapped ServerData param - not reflection).
     *
     * @return true if this was a Steam address and connect was handed off (cancel vanilla).
     */
    public static boolean trySteamConnectFromServerData(Screen parent, ServerData data) {
        if (data == null || data.ip == null || !isSteamServerId(data.ip)) {
            return false;
        }
        Screen p = parent != null ? parent : Minecraft.getInstance().screen;
        interceptSteamConnect(p, data.ip);
        return true;
    }

    /**
     * Opens {@link GuiSteamConnecting} for a SteamID-shaped address, replacing normal vanilla
     * connect.
     */
    private static void interceptSteamConnect(Screen parent, String steamAddr) {
        Minecraft mc = Minecraft.getInstance();
        if (!SteamManager.getInstance().isInitialized()) {
            if (!SteamManager.getInstance().reinit()) {
                SteamBridgeMod.LOG.debug(
                        "Steam not running; opening launch screen before connect to {}", steamAddr);
                mc.setScreen(
                        new GuiSteamResync(
                                parent,
                                () ->
                                        Minecraft.getInstance()
                                                .setScreen(beginSteamConnect(parent, steamAddr)),
                                "steambridge.gui.resync_success_hint_connect"));
                return;
            }
        }
        mc.setScreen(beginSteamConnect(parent, steamAddr));
    }

    /**
     * Tear down any leftover Steam client and open {@link GuiSteamConnecting}. Returns the
     * connecting screen so {@link #onScreenOpening} can replace ConnectScreen cleanly.
     */
    private static GuiSteamConnecting beginSteamConnect(Screen parent, String steamAddr) {
        long steamId = Long.parseLong(extractSteamId(steamAddr));
        SteamBridgeMod.LOG.debug("Intercepted connection to SteamID: {}", steamId);
        SteamClient active = SteamManager.getInstance().getActiveClient();
        if (active != null) {
            try {
                active.disconnect();
            } catch (Exception e) {
                ProblemLog.warn(
                        SteamBridgeMod.LOG,
                        LOG_LIMITER,
                        "VanillaGuiIntegration-warn-2",
                        "[SteamClient] disconnect before reconnect: {}",
                        e.getMessage());
            }
        }
        SteamManager.getInstance().setActiveClient(null);
        steambridge.proxy.SteamUdpProxy.getInstance().stopClient();
        SteamClient client = new SteamClient();
        client.connect(com.codedisaster.steamworks.SteamID.createFromNativeHandle(steamId), parent);
        return new GuiSteamConnecting(parent, client);
    }

    /** Stop vanilla DNS/TCP thread when we replace ConnectScreen with Steam connect. */
    private static void abortVanillaConnect(ConnectScreen screen) {
        try {
            GuiFields.CONNECT_ABORTED.set(screen, true);
            net.minecraft.network.Connection connection =
                    GuiFields.read(GuiFields.CONNECT_CONNECTION, screen);
            if (connection != null) {
                connection.disconnect(
                        net.minecraft.network.chat.Component.literal(
                                "Steam Bridge: aborted vanilla connect"));
                GuiFields.CONNECT_CONNECTION.set(screen, null);
            }
        } catch (RuntimeException failure) {
            ProblemLog.warn(
                    SteamBridgeMod.LOG,
                    LOG_LIMITER,
                    "VanillaGuiIntegration-warn-3",
                    "Could not abort ConnectScreen",
                    failure);
        }
    }

    private static Screen connectScreenParent(ConnectScreen screen) {
        Screen parent = GuiFields.read(GuiFields.CONNECT_PARENT, screen);
        return parent != null ? parent : Minecraft.getInstance().screen;
    }

    /** Selected list entry (not {@code editingServer}, which named field lookup may hit first). */
    private static ServerData resolveSelectedServer(JoinMultiplayerScreen jms) {
        ServerSelectionList list = GuiFields.read(GuiFields.SERVER_LIST, jms);
        Object selected = list == null ? null : list.getSelected();
        return selected instanceof ServerSelectionList.OnlineServerEntry
                ? ((ServerSelectionList.OnlineServerEntry) selected).getServerData()
                : null;
    }

    // -- Steam-server marking (ping suppression) -------------------------------

    private static void markSteamServer(ServerData data) {
        data.pinged = true;
        data.ping = 0L;
        data.motd = Component.translatable("steambridge.gui.server_steam_motd");
        data.status = Component.translatable("steambridge.gui.server_steam_status");
        if (data.version == null) data.version = Component.literal("Steam");
        if (data.playerList == null) data.playerList = java.util.Collections.emptyList();
        try {
            long steamId = Long.parseLong(extractSteamId(data.ip));
            byte[] icon = SteamSocial.ProfileCache.get().getAvatarIconBytes(steamId);
            if (icon != null
                    && icon.length > 0
                    && !java.util.Arrays.equals(icon, data.getIconBytes())) {
                data.setIconBytes(icon);
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Steam multiplayer-list polish throttle. Immediate when the SteamID set changes; otherwise at
     * most every 5s (avatars).
     */
    private static final long STEAM_LIST_MARK_INTERVAL_MS = 5000L;

    private static long lastSteamListMarkMs = 0L;
    private static String lastSteamListFingerprint = "";

    private static String steamListFingerprint(ServerList list) {
        if (list == null) return "";
        StringBuilder sb = new StringBuilder(64);
        try {
            for (int i = 0; i < list.size(); i++) {
                ServerData data = list.get(i);
                if (data == null || !isSteamServerId(data.ip)) continue;
                sb.append(extractSteamId(data.ip)).append('\n');
            }
        } catch (Exception ignored) {
        }
        return sb.toString();
    }

    private static void markAllSteamServers(JoinMultiplayerScreen gui) {
        markAllSteamServers(gui, false);
    }

    private static void markAllSteamServers(JoinMultiplayerScreen gui, boolean force) {
        if (!SteamManager.getInstance().isInitialized()) return;
        ServerList list = gui.getServers();
        if (list == null) return;
        try {
            String fingerprint = steamListFingerprint(list);
            long now = System.currentTimeMillis();
            boolean steamSetChanged = !fingerprint.equals(lastSteamListFingerprint);
            if (!force
                    && !steamSetChanged
                    && (now - lastSteamListMarkMs) < STEAM_LIST_MARK_INTERVAL_MS) {
                return;
            }
            lastSteamListFingerprint = fingerprint;
            lastSteamListMarkMs = now;

            for (int i = 0; i < list.size(); i++) {
                ServerData data = list.get(i);
                if (data == null) continue;
                if (isSteamServerId(data.ip)) {
                    markSteamServer(data);
                }
            }
        } catch (Exception ignored) {
        }
    }

    // -- Events ----------------------------------------------------------------

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof JoinMultiplayerScreen jms) {
            markAllSteamServers(jms);
        }
    }

    /**
     * SteamID for an upcoming vanilla connect. {@link Minecraft#getCurrentServer()} is often still
     * null when {@link ConnectScreen} opens (set only inside {@code connect()} after setScreen).
     * Fall back to the selected multiplayer-list row or Direct Join IP field - {@code mc.screen} is
     * still the previous GUI during Opening / mixin HEAD.
     */
    private static String resolveSteamConnectAddress(Screen previousScreen, Minecraft mc) {
        try {
            ServerData cur = mc.getCurrentServer();
            if (cur != null && isSteamServerId(cur.ip)) {
                return cur.ip;
            }
        } catch (Exception ignored) {
        }

        Screen prev = previousScreen != null ? previousScreen : mc.screen;
        if (prev instanceof JoinMultiplayerScreen jms) {
            ServerData sel = resolveSelectedServer(jms);
            if (sel != null && isSteamServerId(sel.ip)) {
                return sel.ip;
            }
        }
        if (prev instanceof DirectJoinServerScreen) {
            EditBox box = findIpEditBox(prev);
            if (box != null) {
                String v = box.getValue();
                if (isSteamServerId(v)) return v;
            }
        }
        return null;
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Screen next = event.getNewScreen();
        Minecraft mc = Minecraft.getInstance();

        // Catch every path that opens ConnectScreen with a SteamID address:
        // bottom Join/Connect, icon Play overlay, double-click, direct-join confirm.
        // Must NOT rely only on getCurrentServer() - it is usually null here (see log: Unknown
        // host).
        if (next instanceof ConnectScreen connectScreen) {
            // During Opening, mc.screen is still the previous screen (list / direct join).
            String addr = resolveSteamConnectAddress(mc.screen, mc);
            if (addr != null) {
                abortVanillaConnect(connectScreen);
                Screen parent = connectScreenParent(connectScreen);
                if (parent == null) parent = mc.screen;
                final Screen p = parent;
                final String steamAddr = addr;
                SteamBridgeMod.LOG.debug(
                        "Rewriting ConnectScreen -> Steam for {} (previous={})",
                        steamAddr,
                        mc.screen != null ? mc.screen.getClass().getSimpleName() : "null");
                if (!SteamManager.getInstance().isInitialized()
                        && !SteamManager.getInstance().reinit()) {
                    SteamBridgeMod.LOG.debug(
                            "Steam not running; opening launch screen before connect to {}",
                            steamAddr);
                    event.setNewScreen(
                            new GuiSteamResync(
                                    p,
                                    () ->
                                            Minecraft.getInstance()
                                                    .setScreen(beginSteamConnect(p, steamAddr)),
                                    "steambridge.gui.resync_success_hint_connect"));
                } else {
                    event.setNewScreen(beginSteamConnect(p, steamAddr));
                }
                return;
            }
        }

        if (next instanceof ShareToLanScreen) {
            if (isSteamHostSessionActive(mc)) {
                event.setNewScreen(new GuiSteamHostManagement(mc.screen));
                return;
            }
        }
    }

    @SubscribeEvent
    public static void onScreenInitPost(ScreenEvent.Init.Post event) {
        Screen gui = event.getScreen();

        applyPendingSteamId(event, gui);
        injectShareToLanControls(event, gui);
        injectFriendsButton(event, gui);
        injectSteamConnectIntercept(event, gui);
        if (gui instanceof JoinMultiplayerScreen jms) markAllSteamServers(jms, true);
        injectPauseMenuControl(event, gui);
    }

    /**
     * Early wrap for bottom-bar Join/Connect. Play overlay + double-click go through {@link
     * JoinMultiplayerScreen#joinSelectedServer} and are caught in {@link #onScreenOpening} when
     * {@link ConnectScreen} opens (abort leftover vanilla DNS/TCP thread). Address is resolved from
     * list selection / direct-join field (see {@link #resolveSteamConnectAddress}).
     */
    private static void injectSteamConnectIntercept(ScreenEvent.Init.Post event, Screen gui) {
        if (gui instanceof DirectJoinServerScreen) {
            Button join = findButtonByMessage(event, "selectServer.select");
            if (join == null) return;
            wrapOnPress(
                    join,
                    original ->
                            b -> {
                                EditBox ip = findIpEditBox(gui);
                                String addr = ip != null ? ip.getValue() : "";
                                if (isSteamServerId(addr)) {
                                    Screen last = GuiFields.read(GuiFields.DIRECT_PARENT, gui);
                                    interceptSteamConnect(last != null ? last : gui, addr);
                                } else {
                                    original.onPress(b);
                                }
                            });
        } else if (gui instanceof JoinMultiplayerScreen jms) {
            Button join = findButtonByMessage(event, "selectServer.select");
            if (join == null) return;
            wrapOnPress(
                    join,
                    original ->
                            b -> {
                                ServerData selected = resolveSelectedServer(jms);
                                if (selected != null && isSteamServerId(selected.ip)) {
                                    interceptSteamConnect(jms, selected.ip);
                                } else {
                                    original.onPress(b);
                                }
                            });
        }
    }

    // -- Injection helpers -----------------------------------------------------

    private static void applyPendingSteamId(ScreenEvent.Init event, Screen gui) {
        if (pendingSteamId == null) return;
        final String sid = pendingSteamId;
        final String name = pendingServerName;
        pendingSteamId = null;
        pendingServerName = null;

        if (gui instanceof EditServerScreen) {
            ServerData sd = GuiFields.read(GuiFields.EDITOR_SERVER, gui);
            if (sd != null) sd.ip = sid;
            EditBox ip = findIpEditBox(gui);
            if (ip != null) ip.setValue(sid);
            if (name != null) {
                EditBox nameBox = findNameEditBox(gui);
                if (nameBox != null) nameBox.setValue(name);
            }
        } else {
            EditBox tf = findIpEditBox(gui);
            if (tf != null) tf.setValue(sid);
        }
    }

    private static void injectShareToLanControls(ScreenEvent.Init.Post event, Screen gui) {
        if (!(gui instanceof ShareToLanScreen)) return;

        IntegratedServer srv = Minecraft.getInstance().getSingleplayerServer();
        SteamSocial.Worlds.Settings saved = null;
        if (srv != null) {
            saved = SteamSocial.Worlds.get().load(worldKey(srv));
            pendingTransportMode = SteamSocial.Worlds.parseTransportMode(saved.transportMode);
            pendingAccessPolicy = SteamSocial.Worlds.parseAccessPolicy(saved.accessPolicy);
        }

        // Anchor below the Port field (found by type, not a hardcoded offset) so we never
        // overlap vanilla's own "Port" label/edit box regardless of screen height.
        EditBox portEdit = GuiFields.read(GuiFields.LAN_PORT_EDIT, gui);
        int rowY =
                portEdit != null
                        ? portEdit.getY() + portEdit.getHeight() + 20
                        : gui.height / 4 + 62;

        Button access =
                Button.builder(
                                Component.literal(accessPolicyLabel(pendingAccessPolicy)),
                                b -> {
                                    pendingAccessPolicy =
                                            (pendingAccessPolicy
                                                            == SteamServer.AccessPolicy.EVERYONE)
                                                    ? SteamServer.AccessPolicy.FRIENDS_ONLY
                                                    : SteamServer.AccessPolicy.EVERYONE;
                                    b.setMessage(
                                            Component.literal(
                                                    accessPolicyLabel(pendingAccessPolicy)));
                                    saveShareToLanSettings(gui);
                                })
                        .bounds(gui.width / 2 - 155, rowY, 150, 20)
                        .build();

        Button transport =
                Button.builder(
                                Component.literal(transportLabel(pendingTransportMode)),
                                b -> {
                                    pendingTransportMode = nextTransportMode(pendingTransportMode);
                                    b.setMessage(
                                            Component.literal(
                                                    transportLabel(pendingTransportMode)));
                                    saveShareToLanSettings(gui);
                                })
                        .bounds(gui.width / 2 + 5, rowY, 150, 20)
                        .build();

        event.addListener(access);
        event.addListener(transport);

        // Squeeze vanilla's "Start LAN World" + "Cancel" into a 3-button bottom row alongside
        // our new "Open for Steam" button so all three fit without overlapping.
        // Three 96px-wide buttons with 8px gaps, centered: [-152,-56] [-48,48] [56,152]
        Button startLan = findButtonByMessage(event, "lanServer.start");
        Button cancel = findButtonByMessage(event, "gui.cancel");
        int bottomY = gui.height - 28;
        if (startLan != null) {
            startLan.setWidth(96);
            startLan.setX(gui.width / 2 - 152);
            startLan.setY(bottomY);
        }
        if (cancel != null) {
            cancel.setWidth(96);
            cancel.setX(gui.width / 2 + 56);
            cancel.setY(bottomY);
        }
        event.addListener(
                Button.builder(
                                Component.translatable("steambridge.gui.open_steam"),
                                b -> startSteamHost(gui))
                        .bounds(gui.width / 2 - 48, bottomY, 96, 20)
                        .build());
    }

    private static void injectFriendsButton(ScreenEvent.Init.Post event, Screen gui) {
        if (!(gui instanceof EditServerScreen || gui instanceof DirectJoinServerScreen)) return;
        EditBox ip = findIpEditBox(gui);
        if (ip == null) return;

        Button friends =
                Button.builder(
                                Component.translatable("steambridge.gui.friends_short"),
                                b -> {
                                    Minecraft mc = Minecraft.getInstance();
                                    if (gui instanceof EditServerScreen) {
                                        EditBox nameBox = findNameEditBox(gui);
                                        pendingServerName =
                                                nameBox != null ? nameBox.getValue() : null;
                                    } else {
                                        pendingServerName = null;
                                    }
                                    if (SteamManager.getInstance().isInitialized()) {
                                        mc.setScreen(
                                                new GuiSteamFriends(
                                                        gui,
                                                        null,
                                                        steamId -> pendingSteamId = steamId));
                                    } else {
                                        mc.setScreen(
                                                new GuiSteamResync(
                                                        gui, steamId -> pendingSteamId = steamId));
                                    }
                                })
                        .bounds(ip.getX() + ip.getWidth() + 4, ip.getY(), 20, 20)
                        .build();
        event.addListener(friends);
    }

    private static void injectPauseMenuControl(ScreenEvent.Init.Post event, Screen gui) {
        if (!(gui instanceof PauseScreen)) return;
        if (!isSteamHostSessionActive(Minecraft.getInstance())) return;

        // full width row right under Advancements/Statistics, everything below moves down
        Button back = findButtonByMessage(event, "menu.returnToGame");
        Button stats = findButtonByMessage(event, "gui.stats");
        if (stats == null) stats = findButtonByMessage(event, "gui.advancements");
        Button mods = findButtonByMessage(event, "fml.menu.mods");
        int x, y, w;
        if (back != null && stats != null) {
            x = back.getX();
            w = back.getWidth();
            y = stats.getY() + 24;
        } else if (mods != null) {
            x = back != null ? back.getX() : mods.getX();
            w = back != null ? back.getWidth() : mods.getWidth();
            y = mods.getY();
        } else {
            return;
        }
        final int rowShift = 24;
        for (GuiEventListener l : event.getListenersList()) {
            if (l instanceof net.minecraft.client.gui.components.AbstractWidget widget
                    && widget.getY() >= y) {
                widget.setY(widget.getY() + rowShift);
            }
        }

        event.addListener(
                Button.builder(
                                sessionButtonLabel(),
                                b ->
                                        Minecraft.getInstance()
                                                .setScreen(new GuiSteamHostManagement(gui)))
                        .bounds(x, y, w, 20)
                        .build());
    }

    private static Component sessionButtonLabel() {
        SteamServer server = SteamManager.getInstance().getActiveServer();
        int players = server != null && server.isRunning() ? server.getPlayerCount() : 0;
        return Component.translatable("steambridge.gui.session_players", players);
    }

    // -- Host start ------------------------------------------------------------

    private static GameType readLanGameType(Screen gui, IntegratedServer srv) {
        GameType selected = GuiFields.read(GuiFields.LAN_MODE, gui);
        return selected == null ? srv.getDefaultGameType() : selected;
    }

    private static void startSteamHost(Screen gui) {
        Minecraft mc = Minecraft.getInstance();
        IntegratedServer srv = mc.getSingleplayerServer();
        if (srv == null) return;

        if (!SteamManager.getInstance().isInitialized()) {
            // Try reinit first in case Steam was launched recently
            // but the mod hasn't detected it yet.
            if (!SteamManager.getInstance().reinit()) {
                try {
                    SteamAppIdHelper.ensureAppId(mc.gameDirectory);
                    SteamAppIdHelper.launchSteam();
                } catch (Exception e) {
                    ProblemLog.warn(
                            SteamBridgeMod.LOG,
                            LOG_LIMITER,
                            "VanillaGuiIntegration-warn-4",
                            "[SteamHost] Failed to launch Steam: {}",
                            e.getMessage());
                }
                if (mc.player != null) mc.player.displayClientMessage(
                        Component.translatable("steambridge.gui.host_steam_launching")
                                .withStyle(ChatFormatting.YELLOW),
                        false);
                return;
            }
            // reinit succeeded, fall through and open the world
        }

        GameType gameType = readLanGameType(gui, srv);
        boolean commands = Boolean.TRUE.equals(GuiFields.read(GuiFields.LAN_COMMANDS, gui));

        String worldKey = worldKey(srv);
        SteamSocial.Worlds.get().save(worldKey, pendingAccessPolicy, pendingTransportMode);

        Integer selectedPort = GuiFields.read(GuiFields.LAN_PORT, gui);
        int port =
                selectedPort != null && selectedPort > 0 && selectedPort <= 65535
                        ? selectedPort
                        : HttpUtil.getAvailablePort();
        boolean published = srv.isPublished() || srv.publishServer(gameType, commands, port);
        if (!published) {
            if (mc.player != null) {
                if (mc.player != null) mc.player.displayClientMessage(
                        Component.translatable("steambridge.gui.host_failed")
                                .withStyle(ChatFormatting.RED),
                        false);
            }
            return;
        }
        HostAuth.applyAfterPublish(srv);

        SteamServer server = new SteamServer(pendingAccessPolicy, worldKey);
        server.setTransportMode(pendingTransportMode);
        server.setMcPort(srv.getPort());
        server.start();

        if (server.isRunning()) {
            if (mc.player != null) mc.player.displayClientMessage(
                    Component.translatable("steambridge.gui.host_started")
                            .withStyle(ChatFormatting.GREEN),
                    false);
        } else {
            if (mc.player != null) mc.player.displayClientMessage(
                    Component.translatable("steambridge.gui.host_failed")
                            .withStyle(ChatFormatting.RED),
                    false);
        }
        mc.setScreen(null);
    }

    private static void saveShareToLanSettings(Screen gui) {
        Minecraft mc = Minecraft.getInstance();
        IntegratedServer srv = mc.getSingleplayerServer();
        if (srv == null) return;
        SteamSocial.Worlds.get().save(worldKey(srv), pendingAccessPolicy, pendingTransportMode);
    }

    // -- Labels ----------------------------------------------------------------

    private static SteamServer.TransportMode nextTransportMode(SteamServer.TransportMode mode) {
        switch (mode) {
            case AUTO:
                return SteamServer.TransportMode.P2P_ONLY;
            case P2P_ONLY:
                return SteamServer.TransportMode.RELAY_ONLY;
            case RELAY_ONLY:
            default:
                return SteamServer.TransportMode.AUTO;
        }
    }

    private static String transportLabel(SteamServer.TransportMode mode) {
        switch (mode) {
            case P2P_ONLY:
                return I18n.get("steambridge.gui.route_p2p");
            case RELAY_ONLY:
                return I18n.get("steambridge.gui.route_relay");
            case AUTO:
            default:
                return I18n.get("steambridge.gui.route_auto");
        }
    }

    private static String accessPolicyLabel(SteamServer.AccessPolicy policy) {
        return I18n.get(
                policy == SteamServer.AccessPolicy.EVERYONE
                        ? "steambridge.gui.access_everyone"
                        : "steambridge.gui.access_friends");
    }

    /** World folder name - used as the stable per-world settings/ban key. */
    private static String worldKey(IntegratedServer srv) {
        try {
            return srv.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
        } catch (Exception e) {
            return "__default_world__";
        }
    }

    private static boolean isSteamHostSessionActive(Minecraft mc) {
        SteamServer server = SteamManager.getInstance().getActiveServer();
        if (server == null || !server.isRunning()) {
            return false;
        }
        net.minecraft.client.server.IntegratedServer integrated = mc.getSingleplayerServer();
        if (integrated == null) {
            return false;
        }
        try {
            String folder = worldKey(integrated);
            String hosted = server.getWorldKey();
            if (folder != null
                    && !folder.isEmpty()
                    && hosted != null
                    && !hosted.isEmpty()
                    && !hosted.equals("__default_world__")
                    && !folder.equals(hosted)) {
                return false;
            }
        } catch (Throwable ignored) {
        }
        return true;
    }
}
