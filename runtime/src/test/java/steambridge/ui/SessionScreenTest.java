package steambridge.ui;

import static org.junit.Assert.*;

import org.junit.Before;
import org.junit.Test;

import steambridge.core.SessionLog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.LongConsumer;

public class SessionScreenTest {
    static final class Canvas implements UiCanvas {
        final List<String> texts = new ArrayList<>();

        public int textWidth(String text) {
            return text.length() * 6;
        }

        public void fill(int x0, int y0, int x1, int y1, int argb) {}

        public void text(String text, int x, int y, int argb) {
            texts.add(text);
        }

        public boolean image(String id, int x, int y, int w, int h) {
            return true;
        }

        public List<String> wrap(String text, int width) {
            return Arrays.asList(text);
        }
    }

    static final class Host implements UiHost {
        int backs;
        LongConsumer picker;

        public String tr(String key, Object... args) {
            return args.length == 0 ? key : key + Arrays.toString(args);
        }

        public String avatarTexture(long id) {
            return "";
        }

        public boolean saveDiagnostics() {
            return true;
        }

        public boolean inviteFriend(long id) {
            return id == 42;
        }

        public void openFriendPicker(LongConsumer onPick) {
            picker = onPick;
        }

        public void openBanList() {}

        public void back() {
            backs++;
        }
    }

    @Before
    public void reset() {
        SessionLog.clear();
    }

    @Test
    public void noServerShowsNotRunningAndDisablesKickBan() {
        Host host = new Host();
        SessionScreen screen = new SessionScreen(host, () -> null);
        screen.resize(854, 480);
        assertTrue(screen.tick());
        assertFalse(screen.tick());
        List<UiButton> buttons = screen.buttons();
        assertEquals(6, buttons.size());
        assertFalse(buttons.get(1).active);
        assertFalse(buttons.get(2).active);
        Canvas c = new Canvas();
        screen.drawForeground(c, 0, 0);
        assertTrue(c.texts.contains("steambridge.gui.not_running"));
        assertFalse(screen.click(854 - 100, 60));
        screen.press(SessionScreen.B_BACK);
        assertEquals(1, host.backs);
    }

    @Test
    public void diagnosticsAndInviteLabelsUpdateButtons() {
        Host host = new Host();
        SessionScreen screen = new SessionScreen(host, () -> null);
        screen.resize(854, 480);
        screen.tick();
        screen.press(SessionScreen.B_DIAG);
        assertTrue(screen.tick());
        assertEquals("steambridge.gui.diagnostics_saved", screen.buttons().get(4).label);
        assertEquals("steambridge.log.diag_saved", SessionLog.snapshot().get(0).key);
        screen.press(SessionScreen.B_INVITE);
        host.picker.accept(42);
        assertTrue(screen.tick());
        assertEquals("steambridge.gui.invite_sent", screen.buttons().get(0).label);
    }

    @Test
    public void sidePanelShowsEventsAndHidesOnNarrowScreens() {
        Host host = new Host();
        SessionLog.add(SessionLog.Level.ERROR, "steambridge.log.nat_failed");
        SessionScreen screen = new SessionScreen(host, () -> null);
        screen.resize(854, 480);
        Canvas wide = new Canvas();
        screen.drawForeground(wide, 0, 0);
        assertTrue(wide.texts.contains("steambridge.log.nat_failed"));
        screen.resize(400, 300);
        Canvas narrow = new Canvas();
        screen.drawForeground(narrow, 0, 0);
        assertFalse(narrow.texts.contains("steambridge.log.nat_failed"));
    }

    @Test
    public void pingScale() {
        assertEquals(4, SessionScreen.pingBars(30));
        assertEquals(1, SessionScreen.pingBars(500));
        assertEquals(0xFFFF5555, SessionScreen.pingColor(400));
    }

    @Test
    public void banListWithoutServer() {
        Host host = new Host();
        BanListScreen screen = new BanListScreen(host, () -> null);
        screen.resize(854, 480);
        screen.tick();
        assertEquals(2, screen.buttons().size());
        Canvas c = new Canvas();
        screen.drawForeground(c, 0, 0);
        assertTrue(c.texts.contains("steambridge.gui.no_bans"));
        screen.press(BanListScreen.B_BACK);
        assertEquals(1, host.backs);
    }
}
