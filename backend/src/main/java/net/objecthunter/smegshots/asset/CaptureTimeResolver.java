package net.objecthunter.smegshots.asset;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import net.objecthunter.smegshots.media.CaptureDates;
import net.objecthunter.smegshots.media.FileNameDates;

/**
 * Picks an asset's capture time: embedded date (EXIF/XMP wall clock or video creation time), then the client's hint,
 * then a date in the file name, then a weaker embedded date (see {@link CaptureDates.Fallback}), then the file's
 * modification time. {@code takenAtLocal} is the embedded wall clock when there is one, otherwise {@code takenAt} seen
 * in {@code zone}.
 */
public final class CaptureTimeResolver {

    /** How far a client hint may be from an offset-less EXIF time and still count as the same moment. */
    static final Duration HINT_TOLERANCE = Duration.ofMinutes(5);

    private CaptureTimeResolver() {
    }

    public enum Source {
        EMBEDDED,
        HINT,
        FILE_NAME,
        EMBEDDED_FALLBACK,
        FILE_TIME
    }

    public record CaptureTime(Instant takenAt, LocalDateTime takenAtLocal, Source source) {
    }

    /** Everything known about a file's date; any field but {@code zone} may be null. */
    public record Input(
            LocalDateTime embeddedLocal,
            ZoneOffset embeddedOffset,
            Instant embeddedInstant,
            CaptureDates.Fallback fallback,
            String fileName,
            Instant hint,
            ZoneId zone,
            Instant fileModified) {

        public static Builder builder() {
            return new Builder();
        }

        /** The same file facts seen with another client hint and zone. */
        public Input with(final Instant newHint, final ZoneId newZone) {
            return new Input(embeddedLocal, embeddedOffset, embeddedInstant, fallback, fileName, newHint, newZone, fileModified);
        }

        public boolean hasEmbeddedDate() {
            return embeddedLocal != null || embeddedInstant != null;
        }

        public static final class Builder {
            private LocalDateTime embeddedLocal;
            private ZoneOffset embeddedOffset;
            private Instant embeddedInstant;
            private CaptureDates.Fallback fallback;
            private String fileName;
            private Instant hint;
            private ZoneId zone;
            private Instant fileModified;

            private Builder() {
            }

            public Builder embeddedLocal(final LocalDateTime value) {
                this.embeddedLocal = value;
                return this;
            }

            public Builder embeddedOffset(final ZoneOffset value) {
                this.embeddedOffset = value;
                return this;
            }

            public Builder embeddedInstant(final Instant value) {
                this.embeddedInstant = value;
                return this;
            }

            public Builder fallback(final CaptureDates.Fallback value) {
                this.fallback = value;
                return this;
            }

            public Builder fileName(final String value) {
                this.fileName = value;
                return this;
            }

            public Builder hint(final Instant value) {
                this.hint = value;
                return this;
            }

            public Builder zone(final ZoneId value) {
                this.zone = value;
                return this;
            }

            public Builder fileModified(final Instant value) {
                this.fileModified = value;
                return this;
            }

            public Input build() {
                return new Input(embeddedLocal, embeddedOffset, embeddedInstant, fallback, fileName, hint, zone, fileModified);
            }
        }
    }

    /** {@code now} bounds plausible dates; both results are truncated to microseconds like the database columns. */
    public static CaptureTime resolve(final Input input, final Instant now) {
        final ZoneId zone = input.zone();
        final LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        if (input.embeddedLocal() != null) {
            final LocalDateTime local = input.embeddedLocal();
            final Instant takenAt;
            if (input.embeddedOffset() != null) {
                takenAt = local.toInstant(input.embeddedOffset());
            } else if (input.hint() != null && matches(local, input.hint(), zone)) {
                // Same moment as the device saw it; the hint knows the offset the camera did not record.
                takenAt = input.hint();
            } else {
                takenAt = local.atZone(zone).toInstant();
            }
            return result(takenAt, local, Source.EMBEDDED);
        }
        if (input.embeddedInstant() != null
                && CaptureDates.plausible(LocalDateTime.ofInstant(input.embeddedInstant(), ZoneOffset.UTC), nowUtc)) {
            return result(input.embeddedInstant(), LocalDateTime.ofInstant(input.embeddedInstant(), zone), Source.EMBEDDED);
        }
        if (input.hint() != null) {
            return result(input.hint(), LocalDateTime.ofInstant(input.hint(), zone), Source.HINT);
        }
        final Optional<FileNameDates.FileNameDate> named = FileNameDates.parse(input.fileName())
                .filter(date -> CaptureDates.plausible(date.local(), nowUtc));
        if (named.isPresent()) {
            final FileNameDates.FileNameDate date = named.get();
            if (date.utc()) {
                final Instant takenAt = date.local().toInstant(ZoneOffset.UTC);
                return result(takenAt, LocalDateTime.ofInstant(takenAt, zone), Source.FILE_NAME);
            }
            return result(date.local().atZone(zone).toInstant(), date.local(), Source.FILE_NAME);
        }
        final CaptureDates.Fallback fallback = input.fallback();
        if (fallback != null && fallback.instant() != null) {
            return result(fallback.instant(), LocalDateTime.ofInstant(fallback.instant(), zone), Source.EMBEDDED_FALLBACK);
        }
        if (fallback != null && fallback.wallClock() != null) {
            final LocalDateTime local = fallback.wallClock().local();
            final ZoneOffset offset = fallback.wallClock().offset();
            return result(offset != null ? local.toInstant(offset) : local.atZone(zone).toInstant(), local, Source.EMBEDDED_FALLBACK);
        }
        return result(input.fileModified(), LocalDateTime.ofInstant(input.fileModified(), zone), Source.FILE_TIME);
    }

    private static boolean matches(final LocalDateTime local, final Instant hint, final ZoneId zone) {
        final Duration gap = Duration.between(LocalDateTime.ofInstant(hint, zone), local).abs();
        return gap.compareTo(HINT_TOLERANCE) <= 0;
    }

    private static CaptureTime result(final Instant takenAt, final LocalDateTime local, final Source source) {
        return new CaptureTime(takenAt.truncatedTo(ChronoUnit.MICROS), local.truncatedTo(ChronoUnit.MICROS), source);
    }
}
