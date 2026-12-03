package net.objecthunter.smegshots.media;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lenient parsing of embedded date strings (EXIF, XMP, IPTC, PNG, QuickTime) and their plausibility rules. */
public final class CaptureDates {

    /** First photograph; anything earlier is a broken clock or a placeholder. */
    public static final int MIN_YEAR = 1826;

    private static final Pattern DATE_TIME = Pattern.compile(
            "(\\d{4})[:\\-](\\d{2})(?:[:\\-](\\d{2})"
                    + "(?:[ T]+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?:[.,](\\d+))?)?)?"
                    + "\\s*(Z|[+\\-]\\d{2}(?::?\\d{2})?)?");
    private static final Pattern OFFSET = Pattern.compile("(Z)|([+\\-])(\\d{2})(?::?(\\d{2}))?");
    private static final Pattern IPTC_DATE = Pattern.compile("(\\d{4})[:\\-]?(\\d{2})[:\\-]?(\\d{2})");
    private static final Pattern IPTC_TIME = Pattern.compile("(\\d{2}):?(\\d{2}):?(\\d{2})\\s*(Z|[+\\-]\\d{2}(?::?\\d{2})?)?");

    private CaptureDates() {
    }

    /** A wall-clock time and, when the source states it, its UTC offset. */
    public record Parsed(LocalDateTime local, ZoneOffset offset) {
    }

    /**
     * A weaker embedded date, used when nothing says when the picture was taken: either a wall clock with an optional
     * offset, or an absolute instant for sources defined in UTC (GPS time, PNG tIME). Exactly one field is set.
     */
    public record Fallback(Parsed wallClock, Instant instant) {

        public static Fallback of(final Parsed wallClock) {
            return new Fallback(wallClock, null);
        }

        public static Fallback at(final Instant instant) {
            return new Fallback(null, instant);
        }
    }

    /** What a photo's metadata says about its date; either field may be null. */
    public record Embedded(Parsed capture, Fallback fallback) {

        public static final Embedded NONE = new Embedded(null, null);
    }

    /**
     * Parses {@code 2019:05:01 10:00:00}, {@code 2019-05-01T10:00:00.5+02:00} and similar; separators ':' or '-', optional
     * 'T', fractional seconds, trailing NULs and blanks. A date without time means noon. Empty, all-zero and invalid
     * values give empty; plausibility is checked separately.
     */
    public static Optional<Parsed> parse(final String raw) {
        final String value = clean(raw);
        if (value.isEmpty()) {
            return Optional.empty();
        }
        final Matcher m = DATE_TIME.matcher(value);
        if (!m.matches()) {
            return Optional.empty();
        }
        try {
            final int day = m.group(3) == null ? 1 : Integer.parseInt(m.group(3));
            final LocalDateTime local = m.group(4) == null
                    ? LocalDateTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), day, 12, 0)
                    : LocalDateTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), day,
                            Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)),
                            m.group(6) == null ? 0 : Integer.parseInt(m.group(6)),
                            nanos(m.group(7)));
            return Optional.of(new Parsed(local, offset(m.group(8)).orElse(null)));
        } catch (final DateTimeException e) {
            // All-zero dates and impossible fields such as month 13 end up here.
            return Optional.empty();
        }
    }

    /**
     * An IPTC date ({@code 20190501}) with its optional time ({@code 100000+0200}); both also with separators. A date
     * without a usable time means noon.
     */
    public static Optional<Parsed> parseIptc(final String rawDate, final String rawTime) {
        final Matcher date = IPTC_DATE.matcher(clean(rawDate));
        if (!date.matches()) {
            return Optional.empty();
        }
        try {
            final LocalDate day = LocalDate.of(
                    Integer.parseInt(date.group(1)), Integer.parseInt(date.group(2)), Integer.parseInt(date.group(3)));
            final Matcher time = IPTC_TIME.matcher(clean(rawTime));
            if (!time.matches()) {
                return Optional.of(new Parsed(day.atTime(12, 0), null));
            }
            final LocalDateTime local = day.atTime(
                    Integer.parseInt(time.group(1)), Integer.parseInt(time.group(2)), Integer.parseInt(time.group(3)));
            return Optional.of(new Parsed(local, offset(time.group(4)).orElse(null)));
        } catch (final DateTimeException e) {
            return Optional.empty();
        }
    }

    /**
     * A free-text date as PNG's {@code Creation Time} holds it: RFC 1123 ({@code 6 Jun 2000 10:15:30 GMT}, the form
     * the PNG specification suggests) or anything {@link #parse} reads.
     */
    public static Optional<Parsed> parseText(final String raw) {
        final Optional<Parsed> parsed = parse(raw);
        if (parsed.isPresent()) {
            return parsed;
        }
        try {
            final OffsetDateTime time = OffsetDateTime.parse(clean(raw), DateTimeFormatter.RFC_1123_DATE_TIME);
            return Optional.of(new Parsed(time.toLocalDateTime(), time.getOffset()));
        } catch (final DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /** {@code +02:00}, {@code +0200}, {@code +02} or {@code Z}; empty when blank or malformed. */
    public static Optional<ZoneOffset> offset(final String raw) {
        final String value = clean(raw);
        if (value.isEmpty()) {
            return Optional.empty();
        }
        final Matcher m = OFFSET.matcher(value);
        if (!m.matches()) {
            return Optional.empty();
        }
        if (m.group(1) != null) {
            return Optional.of(ZoneOffset.UTC);
        }
        try {
            final int sign = m.group(2).equals("-") ? -1 : 1;
            final int hours = Integer.parseInt(m.group(3));
            final int minutes = m.group(4) == null ? 0 : Integer.parseInt(m.group(4));
            return Optional.of(ZoneOffset.ofHoursMinutes(sign * hours, sign * minutes));
        } catch (final DateTimeException e) {
            return Optional.empty();
        }
    }

    /** EXIF SubSecTime: the digits are a decimal fraction ({@code "5"} is 0.5 s, {@code "050"} is 0.05 s). */
    public static int subSecondNanos(final String raw) {
        final String value = clean(raw);
        int end = 0;
        while (end < value.length() && end < 9 && Character.isDigit(value.charAt(end))) {
            end++;
        }
        return end == 0 ? 0 : nanos(value.substring(0, end));
    }

    /** Within {@value #MIN_YEAR} and one year after {@code now}. */
    public static boolean plausible(final LocalDateTime local, final LocalDateTime now) {
        return local.getYear() >= MIN_YEAR && !local.isAfter(now.plusYears(1));
    }

    private static int nanos(final String fraction) {
        if (fraction == null || fraction.isEmpty()) {
            return 0;
        }
        final String digits = fraction.length() > 9 ? fraction.substring(0, 9) : fraction;
        return Integer.parseInt(digits) * (int) Math.pow(10, 9 - digits.length());
    }

    private static String clean(final String raw) {
        if (raw == null) {
            return "";
        }
        final int nul = raw.indexOf('\0');
        return (nul >= 0 ? raw.substring(0, nul) : raw).strip();
    }
}
