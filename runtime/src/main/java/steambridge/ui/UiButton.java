package steambridge.ui;

/** a button the adapter turns into a native minecraft button */
public final class UiButton {
    public final int id;
    public final String label;
    public final int x, y, width, height;
    public final boolean active;

    public UiButton(int id, String label, int x, int y, int width, int height, boolean active) {
        this.id = id;
        this.label = label;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.active = active;
    }
}
