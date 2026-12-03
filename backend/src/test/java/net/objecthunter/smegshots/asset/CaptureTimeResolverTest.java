package net.objecthunter.smegshots.asset;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import net.objecthunter.smegshots.media.CaptureDates;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CaptureTimeResolverTest {

    private static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instant MTIME = Instant.parse("2026-11-01T08:00:00Z");
    private static final LocalDateTime EXIF = LocalDateTime.of(2026, 9, 26, 11, 28, 26, 500_000_000);

    private static CaptureTimeResolver.Input.Builder base() {
        return CaptureTimeResolver.Input.builder().zone(BERLIN).fileModified(MTIME).fileName("FRK_5900.NEF");
    }

    private static CaptureTimeResolver.CaptureTime resolve(final CaptureTimeResolver.Input.Builder input) {
        return CaptureTimeResolver.resolve(input.build(), NOW);
    }

    @Test
    void exifWithOffsetWinsOverHint() {
        final CaptureTimeResolver.CaptureTime time = resolve(base()
                .embeddedLocal(EXIF).embeddedOffset(ZoneOffset.ofHours(2)).hint(MTIME));
        assertThat(time.takenAt()).isEqualTo(Instant.parse("2026-09-26T09:28:26.5Z"));
        assertThat(time.takenAtLocal()).isEqualTo(EXIF);
        assertThat(time.source()).isEqualTo(CaptureTimeResolver.Source.EMBEDDED);
    }

    @Test
    void exifWithoutOffsetUsesMatchingHintInstant() {
        // The phone was in Tokyo; its hint pins the instant that the bare EXIF wall clock cannot.
        final ZoneId tokyo = ZoneId.of("Asia/Tokyo");
        final Instant hint = EXIF.atZone(tokyo).toInstant().plusSeconds(2);
        final CaptureTimeResolver.CaptureTime time = resolve(base().zone(tokyo).embeddedLocal(EXIF).hint(hint));
        assertThat(time.takenAt()).isEqualTo(hint);
        assertThat(time.takenAtLocal()).isEqualTo(EXIF);
    }

    @Test
    void exifWithoutOffsetIgnoresDistantHint() {
        final CaptureTimeResolver.CaptureTime time = resolve(base().embeddedLocal(EXIF).hint(MTIME));
        assertThat(time.takenAt()).isEqualTo(Instant.parse("2026-09-26T09:28:26.5Z"));
        assertThat(time.takenAtLocal()).isEqualTo(EXIF);
    }

    @Test
    void hintOnlyWithoutEmbeddedDate() {
        final Instant hint = Instant.parse("2025-05-05T05:05:05Z");
        final CaptureTimeResolver.CaptureTime time = resolve(base().fileName("IMG_20190501_100000.jpg").hint(hint));
        assertThat(time.takenAt()).isEqualTo(hint);
        assertThat(time.takenAtLocal()).isEqualTo(LocalDateTime.of(2025, 5, 5, 7, 5, 5));
        assertThat(time.source()).isEqualTo(CaptureTimeResolver.Source.HINT);
    }

    @Test
    void fileNameBeforeFileTime() {
        final CaptureTimeResolver.CaptureTime local = resolve(base().fileName("IMG_20190501_100000.jpg"));
        assertThat(local.takenAtLocal()).isEqualTo(LocalDateTime.of(2019, 5, 1, 10, 0));
        assertThat(local.takenAt()).isEqualTo(Instant.parse("2019-05-01T08:00:00Z"));
        assertThat(local.source()).isEqualTo(CaptureTimeResolver.Source.FILE_NAME);

        final CaptureTimeResolver.CaptureTime pixel = resolve(base().fileName("PXL_20260201_001951482.TS.mp4"));
        assertThat(pixel.takenAt()).isEqualTo(Instant.parse("2026-02-01T00:19:51.482Z"));
        assertThat(pixel.takenAtLocal()).isEqualTo(LocalDateTime.of(2026, 2, 1, 1, 19, 51, 482_000_000));

        final CaptureTimeResolver.CaptureTime mtime = resolve(base());
        assertThat(mtime.takenAt()).isEqualTo(MTIME);
        assertThat(mtime.takenAtLocal()).isEqualTo(LocalDateTime.of(2026, 11, 1, 9, 0));
        assertThat(mtime.source()).isEqualTo(CaptureTimeResolver.Source.FILE_TIME);
    }

    @Test
    void fallbackDateOnlyBeforeFileTime() {
        final CaptureDates.Fallback fallback = CaptureDates.Fallback.at(Instant.parse("2021-03-04T05:06:07Z"));

        final CaptureTimeResolver.CaptureTime used = resolve(base().fallback(fallback));
        assertThat(used.takenAt()).isEqualTo(Instant.parse("2021-03-04T05:06:07Z"));
        assertThat(used.takenAtLocal()).isEqualTo(LocalDateTime.of(2021, 3, 4, 6, 6, 7));
        assertThat(used.source()).isEqualTo(CaptureTimeResolver.Source.EMBEDDED_FALLBACK);

        assertThat(resolve(base().fallback(fallback).fileName("IMG_20190501_100000.jpg")).source())
                .isEqualTo(CaptureTimeResolver.Source.FILE_NAME);
        assertThat(resolve(base().fallback(fallback).hint(MTIME)).source()).isEqualTo(CaptureTimeResolver.Source.HINT);
        assertThat(resolve(base().fallback(fallback).embeddedLocal(EXIF)).source()).isEqualTo(CaptureTimeResolver.Source.EMBEDDED);
        assertThat(resolve(base().fallback(fallback).fileName("clip.mp4").embeddedInstant(Instant.parse("2024-08-01T18:00:00Z"))).source())
                .isEqualTo(CaptureTimeResolver.Source.EMBEDDED);
    }

    @Test
    void fallbackWallClockKeepsItsLocalTime() {
        final LocalDateTime local = LocalDateTime.of(2024, 5, 6, 7, 8, 9);

        final CaptureTimeResolver.CaptureTime withOffset = resolve(base()
                .fallback(CaptureDates.Fallback.of(new CaptureDates.Parsed(local, ZoneOffset.ofHours(-5)))));
        assertThat(withOffset.takenAt()).isEqualTo(Instant.parse("2024-05-06T12:08:09Z"));
        assertThat(withOffset.takenAtLocal()).isEqualTo(local);

        final CaptureTimeResolver.CaptureTime inZone = resolve(base().fallback(CaptureDates.Fallback.of(new CaptureDates.Parsed(local, null))));
        assertThat(inZone.takenAt()).isEqualTo(Instant.parse("2024-05-06T05:08:09Z"));
        assertThat(inZone.takenAtLocal()).isEqualTo(local);
        assertThat(inZone.source()).isEqualTo(CaptureTimeResolver.Source.EMBEDDED_FALLBACK);
    }

    @Test
    void videoCreationTimeThenFileNameThenFileTime() {
        final Instant created = Instant.parse("2024-08-01T18:00:00Z");
        final CaptureTimeResolver.CaptureTime video = resolve(base().fileName("VID_20190501_100000.mp4").embeddedInstant(created));
        assertThat(video.takenAt()).isEqualTo(created);
        assertThat(video.takenAtLocal()).isEqualTo(LocalDateTime.of(2024, 8, 1, 20, 0));

        final CaptureTimeResolver.CaptureTime named = resolve(base().fileName("VID_20190501_100000.mp4"));
        assertThat(named.takenAtLocal()).isEqualTo(LocalDateTime.of(2019, 5, 1, 10, 0));

        final CaptureTimeResolver.CaptureTime implausible = resolve(base().fileName("clip.mp4").embeddedInstant(Instant.parse("1800-01-01T00:00:00Z")));
        assertThat(implausible.takenAt()).isEqualTo(MTIME);
    }
}
