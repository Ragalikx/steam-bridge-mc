package steambridge.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * vanilla server-list style screen: header, scrollable selectable rows, two button rows in the
 * footer and an optional side panel on the left. subclasses supply rows, buttons and the panel.
 */
public abstract class ListScreen {
    public static final int HEADER_H = 33;
    public static final int FOOTER_H = 60;
    public static final int ROW_H = 36;
    public static final int ROW_W = 305;
    public static final int BUTTON_W = 100;

    protected final UiHost host;
    protected int width, height;
    protected int scroll;
    private boolean rebuild;

    protected ListScreen(UiHost host) {
        this.host = host;
    }

    // -- what subclasses provide --------------------------------------------

    protected abstract String title();

    protected abstract int rowCount();

    protected abstract boolean isSelected(int row);

    protected abstract void select(int row);

    protected abstract void drawRow(UiCanvas c, int row, int x, int y, boolean hover);

    /** shown centered when there are no rows */
    protected abstract String emptyText();

    /** six slots, two rows of three; null leaves a slot empty */
    protected abstract UiButton[] buttonSlots(int[] xs, int row1, int row2);

    public abstract void press(int buttonId);

    protected boolean wantsSidePanel() {
        return false;
    }

    protected void drawSidePanel(UiCanvas c, int x0, int y0, int x1, int y1) {}

    /** called every client tick, return true when buttons must be rebuilt */
    protected boolean update() {
        return false;
    }

    // -- layout -----------------------------------------------------------------

    public final void resize(int width, int height) {
        // adapters call this from init(), which already rebuilds the buttons
        this.width = width;
        this.height = height;
    }

    protected final void requestRebuild() {
        rebuild = true;
    }

    /** adapters rebuild their native buttons when this returns true */
    public final boolean tick() {
        if (update()) rebuild = true;
        boolean result = rebuild;
        rebuild = false;
        return result;
    }

    public final List<UiButton> buttons() {
        int left = width / 2 - (BUTTON_W * 3 + 8) / 2;
        int[] xs = {left, left + BUTTON_W + 4, left + (BUTTON_W + 4) * 2};
        List<UiButton> out = new ArrayList<>();
        for (UiButton b : buttonSlots(xs, height - 52, height - 28)) if (b != null) out.add(b);
        return out;
    }

    protected final UiButton button(int id, String key, int x, int y, boolean active, Object... args) {
        return new UiButton(id, host.tr(key, args), x, y, BUTTON_W, 20, active);
    }

    protected final int listTop() {
        return HEADER_H + 4;
    }

    protected final int listBottom() {
        return height - FOOTER_H - 4;
    }

    protected final boolean hasSidePanel() {
        return wantsSidePanel() && width - ROW_W - 30 >= 160;
    }

    protected final int listLeft() {
        return hasSidePanel() ? width - ROW_W - 10 : width / 2 - ROW_W / 2;
    }

    protected final int visibleRows() {
        return Math.max(1, (listBottom() - listTop()) / ROW_H);
    }

    // -- input ------------------------------------------------------------------

    public final void scroll(double amount) {
        int max = Math.max(0, rowCount() - visibleRows());
        scroll = Math.max(0, Math.min(max, scroll + (amount > 0 ? -1 : 1)));
    }

    /** left click, true when it hit a row */
    public final boolean click(double mouseX, double mouseY) {
        int left = listLeft();
        if (mouseX < left || mouseX > left + ROW_W || mouseY < listTop()) return false;
        int row = (int) ((mouseY - listTop()) / ROW_H);
        if (row >= visibleRows()) return false;
        int index = scroll + row;
        if (index < 0 || index >= rowCount()) return false;
        select(index);
        rebuild = true;
        return true;
    }

    // -- drawing ----------------------------------------------------------------

    /** draw before native buttons so they stay on top */
    public final void drawBackground(UiCanvas c) {
        c.fill(0, 0, width, HEADER_H, 0x40000000);
        c.fill(0, HEADER_H, width, HEADER_H + 1, 0x60FFFFFF);
        c.fill(0, height - FOOTER_H - 1, width, height - FOOTER_H, 0x60FFFFFF);
        c.fill(0, height - FOOTER_H, width, height, 0x40000000);
        c.fill(0, HEADER_H + 1, width, height - FOOTER_H - 1, 0x80000000);
    }

    public final void drawForeground(UiCanvas c, int mouseX, int mouseY) {
        c.centered(title(), width / 2, 12, 0xFFFFFFFF);
        if (hasSidePanel()) drawSidePanel(c, 8, listTop() - 2, listLeft() - 14, listBottom());
        int left = listLeft();
        if (rowCount() == 0) {
            c.centered(emptyText(), left + ROW_W / 2, listTop() + 12, 0xFFAAAAAA);
            return;
        }
        scroll = Math.max(0, Math.min(scroll, Math.max(0, rowCount() - visibleRows())));
        int rows = Math.min(visibleRows(), rowCount() - scroll);
        for (int i = 0; i < rows; i++) {
            int row = scroll + i;
            int y = listTop() + i * ROW_H;
            boolean hover =
                    mouseX >= left && mouseX <= left + ROW_W && mouseY >= y && mouseY < y + ROW_H - 2;
            if (isSelected(row)) {
                c.fill(left - 2, y - 2, left + ROW_W + 2, y + ROW_H - 2, 0xFFFFFFFF);
                c.fill(left - 1, y - 1, left + ROW_W + 1, y + ROW_H - 3, 0xFF000000);
            } else if (hover) {
                c.fill(left - 1, y - 1, left + ROW_W + 1, y + ROW_H - 3, 0x30FFFFFF);
            }
            drawRow(c, row, left, y, hover);
        }
    }

    protected final void avatar(UiCanvas c, long steamId, int x, int y) {
        String texture = host.avatarTexture(steamId);
        if (texture == null || texture.isEmpty() || !c.image(texture, x, y, 32, 32))
            c.fill(x, y, x + 32, y + 32, 0xFF3A3A3A);
    }

    protected final int sectionHeader(UiCanvas c, String text, int x0, int x1, int y) {
        int w = c.textWidth(text);
        c.centered(text, (x0 + x1) / 2, y, 0xFFFFFFFF);
        c.fill((x0 + x1) / 2 - w / 2, y + 10, (x0 + x1) / 2 + w / 2, y + 11, 0xFFFFFFFF);
        return y + 15;
    }
}
