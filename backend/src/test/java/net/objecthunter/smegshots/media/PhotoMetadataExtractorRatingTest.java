package net.objecthunter.smegshots.media;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import net.objecthunter.smegshots.TestExif;
import net.objecthunter.smegshots.TestImages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class PhotoMetadataExtractorRatingTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneOffset.UTC);

    // JPEG and TIFF dimensions are read without the RAW preview path, so no preview extractor is needed.
    private final PhotoMetadataExtractor extractor = new PhotoMetadataExtractor(null, CLOCK);

    @TempDir
    private Path dir;

    @Test
    void readsXmpRating() throws IOException {
        assertThat(rating("xmp.jpg", xmp("xmp:Rating=\"4\""))).isEqualTo(4);
        assertThat(rating("decimal.jpg", xmp("xmp:Rating=\"3.0\""))).isEqualTo(3);
    }

    @Test
    void readsExifRating() throws IOException {
        assertThat(rating("exif.jpg", exif(5))).isEqualTo(5);
        assertThat(rating("exif.tif", TestExif.tiff(new TestExif.Ifd().shortValue(TestExif.RATING, 2)))).isEqualTo(2);
    }

    @Test
    void xmpWinsOverExif() throws IOException {
        final byte[] both = TestExif.jpegWithXmp(exif(1), "xmp:Rating=\"4\"");
        assertThat(rating("both.jpg", both)).isEqualTo(4);
    }

    @Test
    void exifIsUsedWhenTheXmpValueIsUnreadable() throws IOException {
        final byte[] both = TestExif.jpegWithXmp(exif(2), "xmp:Rating=\"great\"");
        assertThat(rating("garbage.jpg", both)).isEqualTo(2);
    }

    @Test
    void rejectedAndOutOfRangeValuesAreClamped() throws IOException {
        assertThat(rating("rejected.jpg", xmp("xmp:Rating=\"-1\""))).isZero();
        assertThat(rating("high.jpg", xmp("xmp:Rating=\"9\""))).isEqualTo(5);
    }

    @Test
    void unratedWithoutRatingTag() throws IOException {
        assertThat(rating("plain.jpg", TestImages.jpeg(10, 10, Color.GREEN))).isZero();
        assertThat(rating("date.jpg", xmp("xmp:CreateDate=\"2018-07-08T09:10:11\""))).isZero();
    }

    private static byte[] xmp(final String attributes) {
        return TestExif.jpegWithXmp(TestImages.jpeg(40, 30, Color.BLUE), attributes);
    }

    private static byte[] exif(final int rating) {
        return TestExif.jpegWithExif(TestImages.jpeg(40, 30, Color.BLUE),
                TestExif.tiff(new TestExif.Ifd().shortValue(TestExif.RATING, rating)));
    }

    private int rating(final String name, final byte[] bytes) throws IOException {
        final Path file = dir.resolve(name);
        Files.write(file, bytes);
        return extractor.extract(file).rating();
    }
}
