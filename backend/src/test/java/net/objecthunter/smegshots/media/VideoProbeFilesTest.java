package net.objecthunter.smegshots.media;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;

import net.objecthunter.smegshots.config.SmegshotsProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the real ffprobe on small generated videos, so the command line itself is covered. Runs only where ffprobe is installed. */
@EnabledIf("ffprobeInstalled")
class VideoProbeFilesTest {

    @TempDir
    private Path dir;

    static boolean ffprobeInstalled() {
        return Arrays.stream(System.getenv().getOrDefault("PATH", "").split(File.pathSeparator))
                .anyMatch(directory -> Files.isExecutable(Path.of(directory, "ffprobe")));
    }

    @Test
    void readsThePositionAnAndroidPhoneWrites() throws IOException {
        final VideoInfo info = probe("android-location.mp4");
        assertThat(info.width()).isEqualTo(160);
        assertThat(info.height()).isEqualTo(120);
        assertThat(info.durationMs()).isEqualTo(1000L);
        assertThat(info.latitude()).isEqualTo(48.1372);
        assertThat(info.longitude()).isEqualTo(11.5756);
    }

    @Test
    void readsThePositionAnIphoneWrites() throws IOException {
        final VideoInfo info = probe("apple-location.mov");
        assertThat(info.latitude()).isEqualTo(37.7749);
        assertThat(info.longitude()).isEqualTo(-122.4194);
    }

    @Test
    void aVideoWithoutPositionStillProbes() throws IOException {
        final VideoInfo info = probe("no-location.mp4");
        assertThat(info.width()).isEqualTo(160);
        assertThat(info.latitude()).isNull();
        assertThat(info.longitude()).isNull();
    }

    private VideoInfo probe(final String name) throws IOException {
        final Path file = dir.resolve(name);
        try (InputStream in = VideoProbeFilesTest.class.getResourceAsStream("/video/" + name)) {
            Files.copy(in, file);
        }
        final SmegshotsProperties properties = SmegshotsProperties.builder()
                .storage(new SmegshotsProperties.Storage(dir))
                .trash(new SmegshotsProperties.Trash(Duration.ofDays(30)))
                .media(SmegshotsProperties.Media.builder().ffmpegPath("ffmpeg").ffprobePath("ffprobe").exiftoolPath("exiftool")
                        .thumbnailSize(400).previewSize(1600).tvWidth(1280).tvHeight(720).build())
                .build();
        return new VideoProbe(new ProcessCommandRunner(), properties).probe(file).orElseThrow();
    }
}
