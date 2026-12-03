package net.objecthunter.smegshots.media;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FileNameDatesTest {

    private static FileNameDates.FileNameDate local(final LocalDateTime value) {
        return new FileNameDates.FileNameDate(value, false);
    }

    @Test
    void phoneAndToolPatterns() {
        final LocalDateTime ten = LocalDateTime.of(2019, 5, 1, 10, 0, 0);
        assertThat(FileNameDates.parse("IMG_20190501_100000.jpg")).contains(local(ten));
        assertThat(FileNameDates.parse("IMG_20190501_100000")).contains(local(ten));
        assertThat(FileNameDates.parse("VID_20190501_100000.mp4")).contains(local(ten));
        assertThat(FileNameDates.parse("Screenshot_20190501-100000.png")).contains(local(ten));
        assertThat(FileNameDates.parse("2019-05-01 10.00.00.jpg")).contains(local(ten));
        assertThat(FileNameDates.parse("2019-05-01_10-00-00.jpg")).contains(local(ten));
        assertThat(FileNameDates.parse("20190501_100000.jpg")).contains(local(ten));
        assertThat(FileNameDates.parse("dir/sub/IMG_20190501_100000.jpg")).contains(local(ten));
    }

    @Test
    void pixelNamesAreUtcWithMillis() {
        final FileNameDates.FileNameDate expected = new FileNameDates.FileNameDate(LocalDateTime.of(2026, 2, 1, 0, 19, 51, 482_000_000), true);
        assertThat(FileNameDates.parse("PXL_20260201_001951482.TS.mp4")).contains(expected);
        assertThat(FileNameDates.parse("PXL_20260201_001951482.jpg")).contains(expected);
    }

    @Test
    void dateOnlyMeansNoon() {
        assertThat(FileNameDates.parse("IMG-20190501-WA0001.jpg")).contains(local(LocalDateTime.of(2019, 5, 1, 12, 0)));
        assertThat(FileNameDates.parse("holiday 2019-05-01.jpg")).contains(local(LocalDateTime.of(2019, 5, 1, 12, 0)));
    }

    @Test
    void ignoresNamesWithoutDates() {
        assertThat(FileNameDates.parse("DSC_1234.NEF")).isEmpty();
        assertThat(FileNameDates.parse("FRK_5900.NEF")).isEmpty();
        assertThat(FileNameDates.parse("IMG_20191301_100000.jpg")).isEmpty();
        assertThat(FileNameDates.parse("123456789012.jpg")).isEmpty();
        assertThat(FileNameDates.parse(null)).isEmpty();
    }
}
