package net.objecthunter.smegshots.media;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Capture times encoded in file names by phones and tools, e.g. {@code IMG_20190501_100000.jpg},
 * {@code PXL_20260201_001951482.TS.mp4}, {@code Screenshot_20190501-100000.png}, {@code 2019-05-01 10.00.00.jpg}.
 * Names with only a date ({@code IMG-20190501-WA0001.jpg}) give noon, which keeps the day stable in every zone
 * within twelve hours of the server.
 */
public final class FileNameDates {

    private static final String YEAR = "((?:19|20)\\d{2})";
    // Compact date and time, optional separator and milliseconds: 20190501_100000, 20260201_001951482.
    private static final Pattern COMPACT = Pattern.compile(
            "(?<!\\d)" + YEAR + "(\\d{2})(\\d{2})[_\\-T ]?(\\d{2})(\\d{2})(\\d{2})(\\d{0,3})(?!\\d)");
    // Dashed date with a separated time: 2019-05-01 10.00.00, 2019-05-01_10-00-00.
    private static final Pattern DASHED = Pattern.compile(
            "(?<!\\d)" + YEAR + "-(\\d{2})-(\\d{2})[ _T.\\-](\\d{2})[.\\-:h](\\d{2})[.\\-:m](\\d{2})(?!\\d)");
    private static final Pattern DATE_ONLY = Pattern.compile("(?<!\\d)" + YEAR + "(-?)(\\d{2})\\2(\\d{2})(?!\\d)");
    private static final List<Pattern> DATE_TIMES = List.of(COMPACT, DASHED);

    private FileNameDates() {
    }

    /** {@code utc} marks names that are known to carry UTC rather than local time (Google Pixel {@code PXL_}). */
    public record FileNameDate(LocalDateTime local, boolean utc) {
    }

    public static Optional<FileNameDate> parse(final String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return Optional.empty();
        }
        final String name = baseName(fileName);
        final boolean utc = name.toUpperCase(Locale.ROOT).startsWith("PXL_");
        for (final Pattern pattern : DATE_TIMES) {
            final Matcher m = pattern.matcher(name);
            while (m.find()) {
                final Optional<LocalDateTime> local = dateTime(m);
                if (local.isPresent()) {
                    return Optional.of(new FileNameDate(local.get(), utc));
                }
            }
        }
        final Matcher m = DATE_ONLY.matcher(name);
        while (m.find()) {
            try {
                final LocalDateTime noon = LocalDateTime.of(
                        Integer.parseInt(m.group(1)), Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)), 12, 0);
                return Optional.of(new FileNameDate(noon, false));
            } catch (final DateTimeException e) {
                // Not a date after all; keep looking.
            }
        }
        return Optional.empty();
    }

    private static Optional<LocalDateTime> dateTime(final Matcher m) {
        try {
            final String millis = m.groupCount() >= 7 && m.group(7) != null ? m.group(7) : "";
            final int nanos = millis.length() == 3 ? Integer.parseInt(millis) * 1_000_000 : 0;
            return Optional.of(LocalDateTime.of(
                    Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)), nanos));
        } catch (final DateTimeException e) {
            return Optional.empty();
        }
    }

    /** Last path segment, in case a client sent a relative path. */
    private static String baseName(final String fileName) {
        final int slash = Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\'));
        return slash >= 0 ? fileName.substring(slash + 1) : fileName;
    }
}
