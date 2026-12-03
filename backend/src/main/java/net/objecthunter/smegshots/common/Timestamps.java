package net.objecthunter.smegshots.common;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Instants are truncated to microseconds so Java values round-trip through PostgreSQL unchanged. */
public final class Timestamps {

    private static final long MICROS_PER_SECOND = 1_000_000L;

    private Timestamps() {
    }

    public static Instant now(final Clock clock) {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    public static long toEpochMicros(final Instant instant) {
        return Math.addExact(Math.multiplyExact(instant.getEpochSecond(), MICROS_PER_SECOND), instant.getNano() / 1000L);
    }

    public static Instant fromEpochMicros(final long micros) {
        return Instant.ofEpochSecond(Math.floorDiv(micros, MICROS_PER_SECOND), Math.floorMod(micros, MICROS_PER_SECOND) * 1000L);
    }
}
