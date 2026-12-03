package net.objecthunter.smegshots.media;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import net.objecthunter.smegshots.TestImages;
import net.objecthunter.smegshots.TestRaw;
import net.objecthunter.smegshots.config.SmegshotsProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class RawPreviewExtractorTest {

    @TempDir
    Path dir;

    private final RawPreviewExtractor extractor = new RawPreviewExtractor(new NoExiftool(), properties());

    @Test
    void extractsPreviewFromNefSubIfd() throws IOException {
        final Path nef = Files.write(dir.resolve("a.NEF"), TestRaw.nef(TestImages.jpeg(800, 600, Color.ORANGE), 6));
        final Optional<RawPreviewExtractor.Preview> preview = extractor.extract(nef, 1600);
        assertThat(preview).isPresent();
        assertThat(preview.get().fullWidth()).isEqualTo(800);
        assertThat(preview.get().fullHeight()).isEqualTo(600);
    }

    @Test
    void extractsPreviewFromRafHeader() throws IOException {
        final Path raf = Files.write(dir.resolve("b.raf"), TestRaw.raf(TestImages.jpeg(640, 480, Color.GREEN)));
        assertThat(extractor.extract(raf, 400)).isPresent().get()
                .extracting(RawPreviewExtractor.Preview::fullWidth).isEqualTo(640);
    }

    @Test
    void subsamplesLargePreviews() throws IOException {
        final Path nef = Files.write(dir.resolve("c.nef"), TestRaw.nef(TestImages.jpeg(2400, 1600, Color.BLUE), 1));
        final RawPreviewExtractor.Preview preview = extractor.extract(nef, 400).orElseThrow();
        assertThat(preview.image().getWidth()).isLessThan(2400);
        assertThat(preview.fullWidth()).isEqualTo(2400);
    }

    @Test
    void ignoresFilesWithoutPreview() throws IOException {
        final Path junk = Files.write(dir.resolve("d.cr3"), TestImages.utf8("not a raw file at all"));
        assertThat(extractor.extract(junk, 400)).isEmpty();
    }

    @Test
    void rejectsLosslessJpegSensorData() {
        final byte[] lossless = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xC3, 0, 4, 0, 0};
        final byte[] baseline = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0, 2, (byte) 0xFF, (byte) 0xC0, 0, 4};
        assertThat(RawPreviewExtractor.isDecodableJpeg(lossless)).isFalse();
        assertThat(RawPreviewExtractor.isDecodableJpeg(baseline)).isTrue();
    }

    @Test
    void orientationSixTurnsLandscapeIntoPortrait() {
        final java.awt.image.BufferedImage landscape = new java.awt.image.BufferedImage(40, 20, java.awt.image.BufferedImage.TYPE_INT_RGB);
        landscape.setRGB(0, 0, Color.RED.getRGB());
        final java.awt.image.BufferedImage upright = Orientation.apply(landscape, 6);
        assertThat(upright.getWidth()).isEqualTo(20);
        assertThat(upright.getHeight()).isEqualTo(40);
        assertThat(upright.getRGB(19, 0)).isEqualTo(Color.RED.getRGB());
        assertThat(Orientation.apply(landscape, 8).getRGB(0, 39)).isEqualTo(Color.RED.getRGB());
        assertThat(Orientation.apply(landscape, 3).getRGB(39, 19)).isEqualTo(Color.RED.getRGB());
    }

    @Test
    void rawExtensionsMapToImageMimeTypes() {
        assertThat(MediaKind.mimeTypeForFile("DSC_0001.NEF")).contains("image/x-nikon-nef");
        assertThat(MediaKind.mimeTypeForFile("IMG_1.cr3")).contains("image/x-canon-cr3");
        assertThat(MediaKind.mimeTypeForFile("x.arw")).contains("image/x-sony-arw");
        assertThat(RawFormats.isRaw(Path.of("photo.jpg"))).isFalse();
    }

    private static SmegshotsProperties properties() {
        return SmegshotsProperties.builder()
                .storage(new SmegshotsProperties.Storage(Path.of(".")))
                .trash(new SmegshotsProperties.Trash(Duration.ofDays(30)))
                .media(SmegshotsProperties.Media.builder()
                        .ffmpegPath("ffmpeg")
                        .ffprobePath("ffprobe")
                        .exiftoolPath("/nonexistent/exiftool")
                        .thumbnailSize(400)
                        .previewSize(1600)
                        .tvWidth(1280)
                        .tvHeight(720)
                        .build())
                .admin(new SmegshotsProperties.Admin(""))
                .cors(new SmegshotsProperties.Cors(List.of()))
                .libraries(new SmegshotsProperties.Libraries(Duration.ofHours(1)))
                .uploads(new SmegshotsProperties.Uploads(Duration.ofDays(7)))
                .build();
    }

    private static final class NoExiftool implements CommandRunner {
        @Override
        public CommandResult run(final List<String> command, final Duration timeout) throws IOException {
            throw new IOException("not installed");
        }

        @Override
        public byte[] runForBytes(final List<String> command, final Duration timeout) throws IOException {
            throw new IOException("not installed");
        }
    }
}
