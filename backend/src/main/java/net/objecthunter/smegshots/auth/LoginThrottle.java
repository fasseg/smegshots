package net.objecthunter.smegshots.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import net.objecthunter.smegshots.config.SmegshotsProperties;
import org.springframework.stereotype.Component;

/**
 * Slows password guessing. Wrong passwords are counted per user name and client address, and per user name alone
 * with a five times higher limit, so guessing from many addresses is bounded too while one stranger cannot easily
 * lock a user out. A count over its limit refuses every sign-in it covers, right password or not, until enough of
 * the failures are older than the window. Kept in memory: a restart forgets it, which costs a guesser nothing much.
 */
@Component
public class LoginThrottle {

    static final int NAME_ONLY_FACTOR = 5;
    /** Above this many keys, entries without recent failures are dropped. */
    private static final int SWEEP_ABOVE = 10_000;
    private static final int MAX_KEY_PART = 128;

    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();
    private final int limit;
    private final Duration window;
    private final Clock clock;

    public LoginThrottle(final SmegshotsProperties properties, final Clock clock) {
        this.limit = properties.auth().maxFailedLogins();
        this.window = properties.auth().failedLoginWindow();
        this.clock = clock;
    }

    /** How long this sign-in has to wait, or empty when it may be tried now. */
    public Optional<Duration> blockedFor(final String username, final String address) {
        final Instant now = clock.instant();
        final Optional<Duration> pair = blockedFor(pairKey(username, address), limit, now);
        final Optional<Duration> name = blockedFor(nameKey(username), limit * NAME_ONLY_FACTOR, now);
        if (pair.isPresent() && name.isPresent()) {
            return Optional.of(pair.get().compareTo(name.get()) >= 0 ? pair.get() : name.get());
        }
        return pair.isPresent() ? pair : name;
    }

    public void failed(final String username, final String address) {
        final Instant now = clock.instant();
        if (failures.size() > SWEEP_ABOVE) {
            failures.keySet().forEach(key -> failures.computeIfPresent(key, (k, times) -> recent(times, now).isEmpty() ? null : times));
        }
        for (final String key : new String[] {pairKey(username, address), nameKey(username)}) {
            failures.compute(key, (k, times) -> {
                final Deque<Instant> kept = times == null ? new ArrayDeque<>() : recent(times, now);
                kept.addLast(now);
                return kept;
            });
        }
    }

    /** A sign-in that worked clears the count of that address; the count of the name from elsewhere stays. */
    public void succeeded(final String username, final String address) {
        failures.remove(pairKey(username, address));
    }

    private Optional<Duration> blockedFor(final String key, final int max, final Instant now) {
        if (max <= 0) {
            return Optional.empty();
        }
        final Duration[] wait = {null};
        failures.computeIfPresent(key, (k, times) -> {
            final Deque<Instant> kept = recent(times, now);
            if (kept.size() >= max) {
                // Free again once the oldest failure that still counts towards the limit has aged out.
                final Instant decisive = kept.stream().skip(kept.size() - max).findFirst().orElseThrow();
                wait[0] = Duration.between(now, decisive.plus(window));
            }
            return kept.isEmpty() ? null : kept;
        });
        return Optional.ofNullable(wait[0]).filter(duration -> !duration.isNegative() && !duration.isZero());
    }

    private Deque<Instant> recent(final Deque<Instant> times, final Instant now) {
        final Instant oldest = now.minus(window);
        while (!times.isEmpty() && !times.peekFirst().isAfter(oldest)) {
            times.removeFirst();
        }
        return times;
    }

    private static String nameKey(final String username) {
        return "n:" + part(username);
    }

    private static String pairKey(final String username, final String address) {
        return "p:" + part(address) + "|" + part(username);
    }

    private static String part(final String value) {
        final String text = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        return text.length() > MAX_KEY_PART ? text.substring(0, MAX_KEY_PART) : text;
    }
}
