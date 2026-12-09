package steambridge.ui;

import java.util.List;

/** the few drawing calls the shared screens need, each minecraft version implements them */
public interface UiCanvas {
    int textWidth(String text);

    void fill(int x0, int y0, int x1, int y1, int argb);

    void text(String text, int x, int y, int argb);

    default void centered(String text, int centerX, int y, int argb) {
        text(text, centerX - textWidth(text) / 2, y, argb);
    }

    /** draws a registered texture (avatar) stretched to w x h, false when it can't */
    boolean image(String textureId, int x, int y, int w, int h);

    List<String> wrap(String text, int width);

    default String fit(String text, int maxWidth) {
        if (textWidth(text) <= maxWidth) return text;
        String dots = "...";
        int keep = text.length();
        while (keep > 0 && textWidth(text.substring(0, keep)) + textWidth(dots) > maxWidth) keep--;
        return text.substring(0, keep) + dots;
    }
}
