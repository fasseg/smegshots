package net.objecthunter.smegshots.media;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CaptureDatesTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 10, 12, 0);

    @Test
    void parsesExifAndIsoVariants() {
        assertThat(CaptureDates.parse("2019:05:01 10:00:00")).contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 10, 0), null));
        assertThat(CaptureDates.parse("2019-05-01 10:00:00")).contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 10, 0), null));
        assertThat(CaptureDates.parse("2019-05-01T10:00:00.25")).contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 10, 0, 0, 250_000_000), null));
        assertThat(CaptureDates.parse("2019:05:01 10:00:00\0\0 ")).contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 10, 0), null));
        assertThat(CaptureDates.parse(" 2019-05-01T10:00+02:00")).contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 10, 0), ZoneOffset.ofHours(2)));
        assertThat(CaptureDates.parse("2019-05-01T10:00:00Z")).contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 10, 0), ZoneOffset.UTC));
        assertThat(CaptureDates.parse("2019-05-01")).contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 12, 0), null));
    }

    @Test
    void rejectsZeroBlankAndGarbage() {
        assertThat(CaptureDates.parse("0000:00:00 00:00:00")).isEmpty();
        assertThat(CaptureDates.parse("    :  :     :  :  ")).isEmpty();
        assertThat(CaptureDates.parse("\0\0\0")).isEmpty();
        assertThat(CaptureDates.parse(null)).isEmpty();
        assertThat(CaptureDates.parse("2019:13:01 10:00:00")).isEmpty();
        assertThat(CaptureDates.parse("yesterday")).isEmpty();
    }

    @Test
    void parsesIptcDateWithOptionalTime() {
        assertThat(CaptureDates.parseIptc("20190501", "100203+0200"))
                .contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 10, 2, 3), ZoneOffset.ofHours(2)));
        assertThat(CaptureDates.parseIptc("2019-05-01", "10:02:03-05:30"))
                .contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 10, 2, 3), ZoneOffset.ofHoursMinutes(-5, -30)));
        assertThat(CaptureDates.parseIptc("20190501", "100203")).contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 10, 2, 3), null));
        assertThat(CaptureDates.parseIptc("20190501", null)).contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 12, 0), null));
        assertThat(CaptureDates.parseIptc("20190501", "soon")).contains(new CaptureDates.Parsed(LocalDateTime.of(2019, 5, 1, 12, 0), null));
        assertThat(CaptureDates.parseIptc("00000000", "000000")).isEmpty();
        assertThat(CaptureDates.parseIptc("20191301", "100203")).isEmpty();
        assertThat(CaptureDates.parseIptc("20190501", "256199")).isEmpty();
        assertThat(CaptureDates.parseIptc(null, "100203")).isEmpty();
    }

    @Test
    void parsesFreeTextDates() {
        assertThat(CaptureDates.parseText("6 Jun 2000 10:15:30 GMT"))
                .contains(new CaptureDates.Parsed(LocalDateTime.of(2000, 6, 6, 10, 15, 30), ZoneOffset.UTC));
        assertThat(CaptureDates.parseText("Tue, 6 Jun 2000 10:15:30 +0200"))
                .contains(new CaptureDates.Parsed(LocalDateTime.of(2000, 6, 6, 10, 15, 30), ZoneOffset.ofHours(2)));
        assertThat(CaptureDates.parseText("2000:06:06 10:15:30")).contains(new CaptureDates.Parsed(LocalDateTime.of(2000, 6, 6, 10, 15, 30), null));
        assertThat(CaptureDates.parseText("last summer")).isEmpty();
        assertThat(CaptureDates.parseText(null)).isEmpty();
    }

    @Test
    void plausibilityBounds() {
        assertThat(CaptureDates.plausible(LocalDateTime.of(1825, 12, 31, 0, 0), NOW)).isFalse();
        assertThat(CaptureDates.plausible(LocalDateTime.of(1826, 1, 1, 0, 0), NOW)).isTrue();
        assertThat(CaptureDates.plausible(NOW.plusMonths(11), NOW)).isTrue();
        assertThat(CaptureDates.plausible(NOW.plusYears(1).plusDays(1), NOW)).isFalse();
    }

    @Test
    void offsetsAndSubSeconds() {
        assertThat(CaptureDates.offset("+02:00")).contains(ZoneOffset.ofHours(2));
        assertThat(CaptureDates.offset("-0530")).contains(ZoneOffset.ofHoursMinutes(-5, -30));
        assertThat(CaptureDates.offset("   :  ")).isEmpty();
        assertThat(CaptureDates.subSecondNanos("50")).isEqualTo(500_000_000);
        assertThat(CaptureDates.subSecondNanos("050\0")).isEqualTo(50_000_000);
        assertThat(CaptureDates.subSecondNanos("  ")).isZero();
    }
}
