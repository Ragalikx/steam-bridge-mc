package steambridge.core;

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
        public volatile int count = 1;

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

    /** per player events that steam reports once per connection (game + voice) */
    private static final java.util.Set<String> PER_PLAYER =
            new java.util.HashSet<>(
                    java.util.Arrays.asList(
                            "steambridge.log.chose_relay",
                            "steambridge.log.chose_direct",
                            "steambridge.log.p2p_only_fallback",
                            "steambridge.log.ice_failed",
                            "steambridge.log.relay_faster"));

    private static final long DEDUPE_MS = 15_000;
    private static final java.util.Map<String, Long> recent = new java.util.HashMap<>();

    private static volatile java.util.function.Consumer<Entry> sink;

    /** extra output for new entries, the dedicated server prints them to its console */
    public static void setSink(java.util.function.Consumer<Entry> value) {
        sink = value;
    }

    public static void add(Level level, String key, Object... args) {
        long now = System.currentTimeMillis();
        Entry added;
        synchronized (ENTRIES) {
            if (PER_PLAYER.contains(key) && args.length > 0) {
                String id = key + "|" + args[0];
                Long last = recent.get(id);
                recent.put(id, now);
                if (recent.size() > 256) recent.clear();
                if (last != null && now - last < DEDUPE_MS) return;
            }
            Entry tail = ENTRIES.peekLast();
            if (tail != null
                    && tail.key.equals(key)
                    && java.util.Arrays.equals(tail.args, args)
                    && now - tail.at < 10 * 60_000) {
                tail.count++;
                return;
            }
            added = new Entry(now, level, key, args);
            ENTRIES.addLast(added);
            while (ENTRIES.size() > MAX) ENTRIES.removeFirst();
        }
        java.util.function.Consumer<Entry> out = sink;
        if (out != null) {
            try {
                out.accept(added);
            } catch (RuntimeException ignored) {
            }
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
            recent.clear();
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
