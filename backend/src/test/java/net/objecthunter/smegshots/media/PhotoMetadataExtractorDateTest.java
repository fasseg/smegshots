package net.objecthunter.smegshots.media;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import net.objecthunter.smegshots.TestExif;
import net.objecthunter.smegshots.TestImages;
import net.objecthunter.smegshots.TestPng;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class PhotoMetadataExtractorDateTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneOffset.UTC);

    // Dates are read without the RAW preview path, so no preview extractor is needed.
    private final PhotoMetadataExtractor extractor = new PhotoMetadataExtractor(null, CLOCK);

    @TempDir
    private Path dir;

    @Test
    void findsDateInLaterSubIfdLikeNikonRaw() throws IOException {
        final TestExif.Ifd ifd0 = new TestExif.Ifd()
                .ascii(TestExif.MAKE, "NIKON CORPORATION")
                .children(TestExif.SUB_IFDS,
                        new TestExif.Ifd().longValue(TestExif.NEW_SUBFILE_TYPE, 1),
                        new TestExif.Ifd().longValue(TestExif.NEW_SUBFILE_TYPE, 0))
                .children(TestExif.EXIF_IFD, new TestExif.Ifd()
                        .ascii(TestExif.DATE_TIME_ORIGINAL, "2026:09:26 11:28:26")
                        .ascii(TestExif.SUB_SEC_TIME_ORIGINAL, "50")
                        .undefined(TestExif.MAKER_NOTE, TestExif.nikonWorldTime(60, true)));
        final Path file = write("nikon.nef", TestExif.tiff(ifd0));

        assertThat(extractor.captureDate(file)).contains(new CaptureDates.Parsed(
                LocalDateTime.of(2026, 9, 26, 11, 28, 26, 500_000_000), ZoneOffset.ofHours(2)));
    }

    @Test
    void findsDateOnlyInSecondOfTwoSubIfds() throws IOException {
        final TestExif.Ifd ifd0 = new TestExif.Ifd()
                .children(TestExif.SUB_IFDS,
                        new TestExif.Ifd().longValue(TestExif.NEW_SUBFILE_TYPE, 1),
                        new TestExif.Ifd().ascii(TestExif.DATE_TIME_ORIGINAL, "2024:01:02 03:04:05")
                                .ascii(TestExif.OFFSET_TIME_ORIGINAL, "-05:00"));
        final Path file = write("two.tif", TestExif.tiff(ifd0));

        assertThat(extractor.captureDate(file)).contains(new CaptureDates.Parsed(
                LocalDateTime.of(2024, 1, 2, 3, 4, 5), ZoneOffset.ofHours(-5)));
    }

    @Test
    void offsetTimeBeatsNikonWorldTime() throws IOException {
        final TestExif.Ifd ifd0 = new TestExif.Ifd()
                .ascii(TestExif.MAKE, "NIKON CORPORATION")
                .children(TestExif.EXIF_IFD, new TestExif.Ifd()
                        .ascii(TestExif.DATE_TIME_ORIGINAL, "2026:09:26 11:28:26")
                        .ascii(TestExif.OFFSET_TIME_ORIGINAL, "+09:00")
                        .undefined(TestExif.MAKER_NOTE, TestExif.nikonWorldTime(60, false)));

        assertThat(extractor.captureDate(write("tz.nef", TestExif.tiff(ifd0))).map(CaptureDates.Parsed::offset))
                .contains(ZoneOffset.ofHours(9));
    }

    @Test
    void fallsBackToIfd0DateTimeInJpeg() throws IOException {
        final byte[] tiff = TestExif.tiff(new TestExif.Ifd().ascii(TestExif.DATE_TIME, "2020:02:03 04:05:06"));
        final Path file = write("ifd0.jpg", TestExif.jpegWithExif(TestImages.jpeg(40, 30, Color.RED), tiff));

        final ExtractedPhotoMetadata metadata = extractor.extract(file, false);
        assertThat(metadata.takenAtLocal()).isEqualTo(LocalDateTime.of(2020, 2, 3, 4, 5, 6));
        assertThat(metadata.takenAtOffset()).isNull();
        assertThat(metadata.width()).isEqualTo(40);
    }

    @Test
    void skipsZeroAndImplausibleDates() throws IOException {
        final TestExif.Ifd ifd0 = new TestExif.Ifd()
                .ascii(TestExif.DATE_TIME, "1800:01:01 00:00:00")
                .children(TestExif.EXIF_IFD, new TestExif.Ifd()
                        .ascii(TestExif.DATE_TIME_ORIGINAL, "0000:00:00 00:00:00")
                        .ascii(TestExif.DATE_TIME_DIGITIZED, "2021-01-01 01:01:01"));

        assertThat(extractor.captureDate(write("zero.tif", TestExif.tiff(ifd0))).map(CaptureDates.Parsed::local))
                .contains(LocalDateTime.of(2021, 1, 1, 1, 1, 1));

        final TestExif.Ifd future = new TestExif.Ifd().ascii(TestExif.DATE_TIME, "2099:01:01 00:00:00");
        assertThat(extractor.captureDate(write("future.tif", TestExif.tiff(future)))).isEmpty();
    }

    @Test
    void readsXmpWhenThereIsNoExifDate() throws IOException {
        final byte[] jpeg = TestImages.jpeg(40, 30, Color.BLUE);
        final Path createOnly = write("xmp.jpg", TestExif.jpegWithXmp(jpeg, "xmp:CreateDate=\"2018-07-08T09:10:11+03:00\""));
        assertThat(extractor.captureDate(createOnly)).contains(new CaptureDates.Parsed(
                LocalDateTime.of(2018, 7, 8, 9, 10, 11), ZoneOffset.ofHours(3)));

        final Path both = write("xmp2.jpg", TestExif.jpegWithXmp(jpeg,
                "xmp:CreateDate=\"2018-07-08T09:10:11\" exif:DateTimeOriginal=\"2017-01-02T03:04:05.5\""));
        assertThat(extractor.captureDate(both).map(CaptureDates.Parsed::local))
                .contains(LocalDateTime.of(2017, 1, 2, 3, 4, 5, 500_000_000));
    }

    @Test
    void noDateInPlainJpeg() throws IOException {
        assertThat(extractor.captureDate(write("plain.jpg", TestImages.jpeg(10, 10, Color.GREEN)))).isEmpty();
    }

    @Test
    void pngTimeChunkIsAFallbackInstant() throws IOException {
        final Path file = write("time.png", TestPng.png(20, 10, Color.RED, TestPng.time(LocalDateTime.of(2021, 3, 4, 5, 6, 7))));

        assertThat(extractor.captureDate(file)).isEmpty();
        assertThat(extractor.embeddedDates(file))
                .isEqualTo(new CaptureDates.Embedded(null, CaptureDates.Fallback.at(Instant.parse("2021-03-04T05:06:07Z"))));
        final ExtractedPhotoMetadata metadata = extractor.extract(file, false);
        assertThat(metadata.takenAtLocal()).isNull();
        assertThat(metadata.fallbackDate()).isEqualTo(CaptureDates.Fallback.at(Instant.parse("2021-03-04T05:06:07Z")));
        assertThat(metadata.width()).isEqualTo(20);
    }

    @Test
    void pngCreationTimeBeatsModificationDates() throws IOException {
        final TestPng.Chunk time = TestPng.time(LocalDateTime.of(2021, 3, 4, 5, 6, 7));
        final Path rfc = write("rfc.png", TestPng.png(10, 10, Color.RED, time,
                TestPng.text("Software", "test"), TestPng.text("Creation Time", "6 Jun 2000 10:15:30 +0200")));
        assertThat(extractor.embeddedDates(rfc).fallback()).isEqualTo(CaptureDates.Fallback.of(
                new CaptureDates.Parsed(LocalDateTime.of(2000, 6, 6, 10, 15, 30), ZoneOffset.ofHours(2))));

        final Path iso = write("iso.png", TestPng.png(10, 10, Color.RED, TestPng.text("Creation Time", "2001-02-03T04:05:06")));
        assertThat(extractor.embeddedDates(iso).fallback()).isEqualTo(CaptureDates.Fallback.of(
                new CaptureDates.Parsed(LocalDateTime.of(2001, 2, 3, 4, 5, 6), null)));

        final Path garbage = write("garbage.png", TestPng.png(10, 10, Color.RED, time, TestPng.text("Creation Time", "last summer")));
        assertThat(extractor.embeddedDates(garbage).fallback()).isEqualTo(CaptureDates.Fallback.at(Instant.parse("2021-03-04T05:06:07Z")));
    }

    @Test
    void xmpModificationDatesInOrderWithMetadataDateLast() throws IOException {
        final CaptureDates.Fallback metadataDate = CaptureDates.Fallback.of(
                new CaptureDates.Parsed(LocalDateTime.of(2024, 5, 6, 7, 8, 9), ZoneOffset.ofHours(2)));
        final String metadataOnly = "xmp:MetadataDate=\"2024-05-06T07:08:09+02:00\"";
        final Path png = write("meta.png", TestPng.png(10, 10, Color.BLUE, TestPng.xmp(metadataOnly)));
        assertThat(extractor.captureDate(png)).isEmpty();
        assertThat(extractor.embeddedDates(png).fallback()).isEqualTo(metadataDate);

        final Path withTime = write("meta-time.png", TestPng.png(10, 10, Color.BLUE,
                TestPng.xmp(metadataOnly), TestPng.time(LocalDateTime.of(2021, 3, 4, 5, 6, 7))));
        assertThat(extractor.embeddedDates(withTime).fallback()).isEqualTo(CaptureDates.Fallback.at(Instant.parse("2021-03-04T05:06:07Z")));

        final byte[] jpeg = TestImages.jpeg(40, 30, Color.BLUE);
        final Path modified = write("modified.jpg", TestExif.jpegWithXmp(jpeg,
                metadataOnly + " tiff:DateTime=\"2022-01-01T00:00:00\" xmp:ModifyDate=\"2023-02-03T04:05:06\""));
        assertThat(extractor.embeddedDates(modified).fallback()).isEqualTo(CaptureDates.Fallback.of(
                new CaptureDates.Parsed(LocalDateTime.of(2023, 2, 3, 4, 5, 6), null)));

        final Path tiffDate = write("tiff-date.jpg", TestExif.jpegWithXmp(jpeg, metadataOnly + " tiff:DateTime=\"2022-01-01T00:00:00\""));
        assertThat(extractor.embeddedDates(tiffDate).fallback()).isEqualTo(CaptureDates.Fallback.of(
                new CaptureDates.Parsed(LocalDateTime.of(2022, 1, 1, 0, 0), null)));

        // XMP's exif:DateTimeDigitized is an alias of xmp:CreateDate, so it already counts as a capture date.
        final Path digitized = write("digitized.jpg", TestExif.jpegWithXmp(jpeg,
                metadataOnly + " exif:DateTimeDigitized=\"2019-09-09T09:09:09\""));
        assertThat(extractor.embeddedDates(digitized)).isEqualTo(new CaptureDates.Embedded(
                new CaptureDates.Parsed(LocalDateTime.of(2019, 9, 9, 9, 9, 9), null), metadataDate));
    }

    @Test
    void captureDateStaysPrimaryNextToAFallback() throws IOException {
        final Path file = write("both.jpg", TestExif.jpegWithXmp(TestImages.jpeg(40, 30, Color.BLUE),
                "xmp:CreateDate=\"2018-07-08T09:10:11\" xmp:MetadataDate=\"2024-05-06T07:08:09Z\""));

        assertThat(extractor.embeddedDates(file)).isEqualTo(new CaptureDates.Embedded(
                new CaptureDates.Parsed(LocalDateTime.of(2018, 7, 8, 9, 10, 11), null),
                CaptureDates.Fallback.of(new CaptureDates.Parsed(LocalDateTime.of(2024, 5, 6, 7, 8, 9), ZoneOffset.UTC))));
    }

    @Test
    void gpsTimeIsAFallbackInstant() throws IOException {
        final TestExif.Ifd ifd0 = new TestExif.Ifd()
                .children(TestExif.GPS_IFD, new TestExif.Ifd()
                        .rationals(TestExif.GPS_TIME_STAMP, 10, 11, 12)
                        .ascii(TestExif.GPS_DATE_STAMP, "2017:08:09"));
        final Path file = write("gps.jpg", TestExif.jpegWithExif(TestImages.jpeg(40, 30, Color.RED), TestExif.tiff(ifd0)));

        assertThat(extractor.embeddedDates(file))
                .isEqualTo(new CaptureDates.Embedded(null, CaptureDates.Fallback.at(Instant.parse("2017-08-09T10:11:12Z"))));
    }

    @Test
    void iptcCreationDates() throws IOException {
        final byte[] jpeg = TestImages.jpeg(40, 30, Color.RED);
        final Path created = write("iptc.jpg", TestExif.jpegWithIptc(jpeg,
                new TestExif.IptcField(TestExif.IPTC_DIGITAL_DATE_CREATED, "20100101"),
                new TestExif.IptcField(TestExif.IPTC_DATE_CREATED, "20150607"),
                new TestExif.IptcField(TestExif.IPTC_TIME_CREATED, "080910+0200")));
        assertThat(extractor.embeddedDates(created).fallback()).isEqualTo(CaptureDates.Fallback.of(
                new CaptureDates.Parsed(LocalDateTime.of(2015, 6, 7, 8, 9, 10), ZoneOffset.ofHours(2))));

        final Path digital = write("iptc-digital.jpg", TestExif.jpegWithIptc(jpeg,
                new TestExif.IptcField(TestExif.IPTC_DATE_CREATED, "00000000"),
                new TestExif.IptcField(TestExif.IPTC_DIGITAL_DATE_CREATED, "20100102"),
                new TestExif.IptcField(TestExif.IPTC_DIGITAL_TIME_CREATED, "030405")));
        assertThat(extractor.embeddedDates(digital).fallback()).isEqualTo(CaptureDates.Fallback.of(
                new CaptureDates.Parsed(LocalDateTime.of(2010, 1, 2, 3, 4, 5), null)));
    }

    @Test
    void skipsImplausibleFallbackDates() throws IOException {
        final Path old = write("old.png", TestPng.png(10, 10, Color.RED,
                TestPng.time(LocalDateTime.of(1700, 1, 1, 0, 0)), TestPng.xmp("xmp:MetadataDate=\"2024-05-06T07:08:09\"")));
        assertThat(extractor.embeddedDates(old).fallback()).isEqualTo(CaptureDates.Fallback.of(
                new CaptureDates.Parsed(LocalDateTime.of(2024, 5, 6, 7, 8, 9), null)));

        final Path future = write("future.png", TestPng.png(10, 10, Color.RED, TestPng.time(LocalDateTime.of(2099, 1, 1, 0, 0))));
        assertThat(extractor.embeddedDates(future)).isEqualTo(CaptureDates.Embedded.NONE);
        assertThat(extractor.embeddedDates(write("plain.png", TestPng.png(10, 10, Color.RED)))).isEqualTo(CaptureDates.Embedded.NONE);
    }

    /** Manual check against the reporter's Nikon D7100 file when it sits at the repository root; never committed. */
    @Test
    void realNikonD7100FileWhenPresent() {
        final Path nef = Path.of("..", "FRK_5900.NEF");
        Assumptions.assumeTrue(Files.isReadable(nef), "FRK_5900.NEF not present");
        final Optional<CaptureDates.Parsed> date = extractor.captureDate(nef);
        System.out.println("FRK_5900.NEF capture date: " + date);
        assertThat(date).contains(new CaptureDates.Parsed(
                LocalDateTime.of(2026, 9, 26, 11, 28, 26, 500_000_000), ZoneOffset.ofHours(2)));
    }

    private Path write(final String name, final byte[] bytes) throws IOException {
        final Path file = dir.resolve(name);
        Files.write(file, bytes);
        return file;
    }
}
