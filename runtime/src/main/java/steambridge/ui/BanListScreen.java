package steambridge.ui;

import steambridge.steam.SteamBanStore;
import steambridge.steam.SteamServerBase;

import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/** blocked players of the current world, select one and unban */
public final class BanListScreen extends ListScreen {
    public static final int B_UNBAN = 1, B_BACK = 2;

    private final Supplier<? extends SteamServerBase> serverSource;
    private List<SteamBanStore.Record> bans = Collections.emptyList();
    private String key = "";
    private long selectedId;

    public BanListScreen(UiHost host, Supplier<? extends SteamServerBase> serverSource) {
        super(host);
        this.serverSource = serverSource;
        reload();
    }

    private void reload() {
        SteamServerBase server = serverSource.get();
        bans = server != null ? server.getBanRecords() : Collections.<SteamBanStore.Record>emptyList();
    }

    private SteamBanStore.Record selected() {
        for (SteamBanStore.Record ban : bans) if (ban.getSteamId() == selectedId) return ban;
        return null;
    }

    @Override
    protected String title() {
        return host.tr("steambridge.gui.banned");
    }

    @Override
    protected int rowCount() {
        return bans.size();
    }

    @Override
    protected boolean isSelected(int row) {
        return bans.get(row).getSteamId() == selectedId;
    }

    @Override
    protected void select(int row) {
        selectedId = bans.get(row).getSteamId();
    }

    @Override
    protected String emptyText() {
        return host.tr("steambridge.gui.no_bans");
    }

    @Override
    protected boolean update() {
        reload();
        StringBuilder now = new StringBuilder();
        for (SteamBanStore.Record ban : bans) now.append(ban.getSteamId()).append(',');
        if (now.toString().equals(key)) return false;
        key = now.toString();
        if (selected() == null) selectedId = 0L;
        return true;
    }

    @Override
    protected UiButton[] buttonSlots(int[] xs, int row1, int row2) {
        return new UiButton[] {
            null,
            button(B_UNBAN, "steambridge.gui.unban", xs[1], row1, selected() != null),
            null,
            null,
            button(B_BACK, "gui.back", xs[1], row2, true),
            null
        };
    }

    @Override
    public void press(int id) {
        if (id == B_BACK) {
            host.back();
            return;
        }
        SteamServerBase server = serverSource.get();
        SteamBanStore.Record ban = selected();
        if (id == B_UNBAN && server != null && ban != null) {
            server.unbanPlayer(ban.getSteamId());
            selectedId = 0L;
            reload();
            requestRebuild();
        }
    }

    @Override
    protected void drawRow(UiCanvas c, int row, int left, int y, boolean hover) {
        SteamBanStore.Record ban = bans.get(row);
        avatar(c, ban.getSteamId(), left + 2, y + 1);
        int textX = left + 40, textW = ROW_W - 44;
        String name = ban.getSteamName().isEmpty() ? Long.toUnsignedString(ban.getSteamId()) : ban.getSteamName();
        c.text(c.fit(name, textW), textX, y + 6, 0xFFFFFFFF);
        String detail = ban.getMinecraftName();
        if (ban.getBannedAt() > 0)
            detail = (detail.isEmpty() ? "" : detail + " · ")
                    + new java.text.SimpleDateFormat("dd.MM.yyyy").format(new java.util.Date(ban.getBannedAt()));
        c.text(c.fit(detail, textW), textX, y + 19, 0xFF808080);
    }
}
