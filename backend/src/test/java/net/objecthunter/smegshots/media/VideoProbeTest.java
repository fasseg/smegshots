package net.objecthunter.smegshots.media;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VideoProbeTest {

    @Test
    void parsesFfprobeOutputAndSwapsDimensionsForRotatedVideo() {
        final String output = """
                width=1920
                height=1080
                duration=12.345000
                TAG:rotate=90
                rotation=-90
                duration=12.400000
                TAG:creation_time=2026-03-04T05:06:07.000000Z
                """;
        final VideoInfo info = VideoProbe.parse(output);
        assertThat(info.width()).isEqualTo(1080);
        assertThat(info.height()).isEqualTo(1920);
        assertThat(info.durationMs()).isEqualTo(12345L);
        assertThat(info.creationTime()).isEqualTo(Instant.parse("2026-03-04T05:06:07Z"));
    }

    @Test
    void toleratesMissingValues() {
        final VideoInfo info = VideoProbe.parse("width=640\nheight=480\nduration=N/A\n");
        assertThat(info.width()).isEqualTo(640);
        assertThat(info.height()).isEqualTo(480);
        assertThat(info.durationMs()).isNull();
        assertThat(info.creationTime()).isNull();
    }

    @Test
    void ignoresEpochZeroCreationTimes() {
        assertThat(VideoProbe.parse("TAG:creation_time=1970-01-01T00:00:00.000000Z\n").creationTime()).isNull();
        assertThat(VideoProbe.parse("TAG:creation_time=1904-01-01T00:00:00.000000Z\n").creationTime()).isNull();
    }

    @Test
    void readsThePositionFromAndroidAndAppleTags() {
        final VideoInfo android = VideoProbe.parse("width=160\nTAG:location-eng=+48.1372+011.5756/\nTAG:location=+48.1372+011.5756/\n");
        assertThat(android.latitude()).isEqualTo(48.1372);
        assertThat(android.longitude()).isEqualTo(11.5756);
        final VideoInfo apple = VideoProbe.parse("TAG:com.apple.quicktime.location.ISO6709=+37.7749-122.4194+010.000/\n");
        assertThat(apple.latitude()).isEqualTo(37.7749);
        assertThat(apple.longitude()).isEqualTo(-122.4194);
    }

    @Test
    void aVideoWithoutAUsablePositionHasNone() {
        assertThat(VideoProbe.parse("width=160\nheight=120\n").latitude()).isNull();
        final VideoInfo noFix = VideoProbe.parse("TAG:location=+00.0000+000.0000/\n");
        assertThat(noFix.latitude()).isNull();
        assertThat(noFix.longitude()).isNull();
        // An unreadable tag does not hide a readable one.
        assertThat(VideoProbe.parse("TAG:location=here\nTAG:location-eng=+48.1372+011.5756/\n").latitude()).isEqualTo(48.1372);
    }
}
