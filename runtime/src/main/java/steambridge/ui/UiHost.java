package steambridge.ui;

import java.util.function.LongConsumer;

/** what the shared screens ask from the game side */
public interface UiHost {
    String tr(String key, Object... args);

    /** avatar texture id for drawing, "" when not ready */
    String avatarTexture(long steamId);

    boolean saveDiagnostics();

    boolean inviteFriend(long steamId);

    void openFriendPicker(LongConsumer onPick);

    void openBanList();

    void back();
}
