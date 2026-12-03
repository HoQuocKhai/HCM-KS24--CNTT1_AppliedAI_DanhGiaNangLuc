package vn.rikkei.helpdesk.ai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class TriageCache {

    private static final Duration TTL = Duration.ofMinutes(10);
    private static final int MAX_ENTRIES = 1000;
    private final Map<Key, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);
    private final Clock clock;

    public TriageCache(Clock clock) {
        this.clock = clock;
    }

    public synchronized TriageResponse get(TriageRequest request) {
        Key key = Key.from(request);
        Entry entry = entries.get(key);
        if (entry == null) {
            return null;
        }
        if (!clock.instant().isBefore(entry.expiresAt())) {
            entries.remove(key);
            return null;
        }
        return entry.response();
    }

    public synchronized void put(TriageRequest request, TriageResponse response) {
        Instant now = clock.instant();
        entries.values().removeIf(entry -> !now.isBefore(entry.expiresAt()));
        Key key = Key.from(request);
        if (!entries.containsKey(key) && entries.size() >= MAX_ENTRIES) {
            entries.remove(entries.keySet().iterator().next());
        }
        entries.put(key, new Entry(now.plus(TTL), response));
    }

    synchronized void clear() {
        entries.clear();
    }

    private record Key(String subject, String body) {
        static Key from(TriageRequest request) {
            return new Key(request.subject().strip().toLowerCase(Locale.ROOT),
                    request.body().strip().toLowerCase(Locale.ROOT));
        }
    }

    private record Entry(Instant expiresAt, TriageResponse response) {
    }
}
