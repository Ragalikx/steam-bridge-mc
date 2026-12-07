package steambridge.steam;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** host side session events for the ui. keys are translation keys, args are plain strings */
public final class SessionLog {
    public enum Level {
        INFO,
        GOOD,
        WARN,
        ERROR
    }

    public static final class Entry {
        public final long at;
        public final Level level;
        public final String key;
        public final Object[] args;

        Entry(long at, Level level, String key, Object[] args) {
            this.at = at;
            this.level = level;
            this.key = key;
            this.args = args;
        }
    }

    private static final int MAX = 200;
    private static final ArrayDeque<Entry> ENTRIES = new ArrayDeque<>();

    private SessionLog() {}

    public static void add(Level level, String key, Object... args) {
        synchronized (ENTRIES) {
            ENTRIES.addLast(new Entry(System.currentTimeMillis(), level, key, args));
            while (ENTRIES.size() > MAX) ENTRIES.removeFirst();
        }
    }

    public static List<Entry> snapshot() {
        synchronized (ENTRIES) {
            return new ArrayList<>(ENTRIES);
        }
    }

    public static void clear() {
        synchronized (ENTRIES) {
            ENTRIES.clear();
        }
    }

    /**
     * turns a steam end reason into a log key. ranges per steamnetworkingtypes.h: 1xxx app, 3xxx
     * local problem, 4xxx remote problem, 5xxx misc.
     */
    public static String endReasonKey(int state, int reason) {
        if (reason == 5001 || reason == 4001) return "steambridge.log.timeout";
        if (reason == 5003 || reason == 5009 || reason == 5007)
            return "steambridge.log.no_route";
        if (reason == 4002 || reason == 4003 || reason == 4006 || reason == 5002)
            return "steambridge.log.auth_failed";
        if (reason >= 3000 && reason < 4000) return "steambridge.log.host_network";
        if (reason >= 1000 && reason < 2000) return "steambridge.log.left";
        if (reason >= 2000 && reason < 3000) return "steambridge.log.guest_error";
        return state == 4 ? "steambridge.log.left" : "steambridge.log.dropped";
    }
}
