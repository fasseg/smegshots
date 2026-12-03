package net.objecthunter.smegshots.media;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the position from an ISO 6709 string, the form cameras and phones write into video containers:
 * {@code +48.1372+011.5756/}, optionally followed by an altitude and a reference system, which are ignored.
 */
public final class Iso6709 {

    /** A position in decimal degrees. */
    public record GeoPoint(double latitude, double longitude) {
    }

    private static final Pattern POSITION = Pattern.compile("^([+-])(\\d+)(\\.\\d+)?([+-])(\\d+)(\\.\\d+)?");

    private Iso6709() {
    }

    /** Empty for anything unreadable, out of range, or exactly 0/0, which devices write when they had no fix. */
    public static Optional<GeoPoint> parse(final String text) {
        if (text == null) {
            return Optional.empty();
        }
        final Matcher matcher = POSITION.matcher(text.strip());
        if (!matcher.find()) {
            return Optional.empty();
        }
        final Double latitude = degrees(matcher.group(1), matcher.group(2), matcher.group(3), 2);
        final Double longitude = degrees(matcher.group(4), matcher.group(5), matcher.group(6), 3);
        if (latitude == null || longitude == null || Math.abs(latitude) > 90.0 || Math.abs(longitude) > 180.0
                || (latitude == 0.0 && longitude == 0.0)) {
            return Optional.empty();
        }
        return Optional.of(new GeoPoint(latitude, longitude));
    }

    /**
     * The whole digits tell the form: {@code degreeDigits} of them are degrees, two more add minutes (DDMM.m), four
     * more add seconds (DDMMSS.s). The fraction belongs to the last unit.
     */
    private static Double degrees(final String sign, final String whole, final String fraction, final int degreeDigits) {
        final int extra = whole.length() - degreeDigits;
        if (extra != 0 && extra != 2 && extra != 4) {
            return null;
        }
        final double fractionValue = fraction == null ? 0.0 : Double.parseDouble("0" + fraction);
        final int degrees = Integer.parseInt(whole.substring(0, degreeDigits));
        final double value;
        if (extra == 0) {
            value = degrees + fractionValue;
        } else {
            final int minutes = Integer.parseInt(whole.substring(degreeDigits, degreeDigits + 2));
            final double seconds = extra == 4 ? Integer.parseInt(whole.substring(degreeDigits + 2)) + fractionValue : 0.0;
            final double minuteValue = extra == 2 ? minutes + fractionValue : minutes;
            if (minuteValue >= 60.0 || seconds >= 60.0) {
                return null;
            }
            value = degrees + minuteValue / 60.0 + seconds / 3600.0;
        }
        return sign.equals("-") ? -value : value;
    }
}
