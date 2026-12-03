package net.objecthunter.smegshots.asset;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;

import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.error.UnsupportedMediaTypeException;
import net.objecthunter.smegshots.media.CaptureDates;
import net.objecthunter.smegshots.media.ExtractedPhotoMetadata;
import net.objecthunter.smegshots.media.MediaKind;
import net.objecthunter.smegshots.media.PhotoMetadataExtractor;
import net.objecthunter.smegshots.media.RawFormats;
import net.objecthunter.smegshots.media.VideoInfo;
import net.objecthunter.smegshots.media.VideoProbe;
import org.springframework.stereotype.Component;

/** Reads a media file and fills an asset builder with everything the file itself can tell. */
@Component
public class AssetDescriber {

    private final PhotoMetadataExtractor photoMetadata;
    private final VideoProbe videoProbe;
    private final Clock clock;

    public AssetDescriber(final PhotoMetadataExtractor photoMetadata, final VideoProbe videoProbe, final Clock clock) {
        this.photoMetadata = photoMetadata;
        this.videoProbe = videoProbe;
        this.clock = clock;
    }

    /**
     * {@code takenAtHint} is the client's capture instant, used when the file has no embedded date or to place an
     * offset-less EXIF time; {@code zone} resolves wall-clock times.
     */
    public record Input(UUID ownerId, Path file, String fileName, String mimeType, String checksum, Instant takenAtHint, ZoneId zone) {


        public static Builder builder() {
            return new Builder();
        }

        public static final class Builder {
            private UUID ownerId;
            private Path file;
            private String fileName;
            private String mimeType;
            private String checksum;
            private Instant takenAtHint;
            private ZoneId zone;

            private Builder() {
            }

            public Builder ownerId(final UUID value) {
                this.ownerId = value;
                return this;
            }

            public Builder file(final Path value) {
                this.file = value;
                return this;
            }

            public Builder fileName(final String value) {
                this.fileName = value;
                return this;
            }

            public Builder mimeType(final String value) {
                this.mimeType = value;
                return this;
            }

            public Builder checksum(final String value) {
                this.checksum = value;
                return this;
            }

            public Builder takenAtHint(final Instant value) {
                this.takenAtHint = value;
                return this;
            }

            public Builder zone(final ZoneId value) {
                this.zone = value;
                return this;
            }

            public Input build() {
                return new Input(ownerId, file, fileName, mimeType, checksum, takenAtHint, zone);
            }
        }
    }

    public record Description(Asset.Builder assetBuilder, UUID id, MediaKind kind, LocalDateTime takenAtLocal, Long durationMs) {

        public static Builder builder() {
            return new Builder();
        }

        public static final class Builder {
            private Asset.Builder assetBuilder;
            private UUID id;
            private MediaKind kind;
            private LocalDateTime takenAtLocal;
            private Long durationMs;

            private Builder() {
            }

            public Builder assetBuilder(final Asset.Builder value) {
                this.assetBuilder = value;
                return this;
            }

            public Builder id(final UUID value) {
                this.id = value;
                return this;
            }

            public Builder kind(final MediaKind value) {
                this.kind = value;
                return this;
            }

            public Builder takenAtLocal(final LocalDateTime value) {
                this.takenAtLocal = value;
                return this;
            }

            public Builder durationMs(final Long value) {
                this.durationMs = value;
                return this;
            }

            public Description build() {
                return new Description(assetBuilder, id, kind, takenAtLocal, durationMs);
            }
        }
    }

    /**
     * Date facts of a stored file for {@link CaptureTimeResolver}, read like {@link #describe} does but without
     * dimensions or derivatives. {@code fileName} is the original name; hint and zone are left for the caller.
     */
    public CaptureTimeResolver.Input captureFacts(final Path file, final String fileName, final MediaKind kind) throws IOException {
        final CaptureTimeResolver.Input.Builder input = CaptureTimeResolver.Input.builder()
                .fileName(fileName)
                .fileModified(Files.getLastModifiedTime(file).toInstant());
        if (kind == MediaKind.PHOTO) {
            final CaptureDates.Embedded dates = photoMetadata.embeddedDates(file);
            if (dates.capture() != null) {
                input.embeddedLocal(dates.capture().local()).embeddedOffset(dates.capture().offset());
            }
            input.fallback(dates.fallback());
        } else {
            input.embeddedInstant(videoProbe.probe(file).map(VideoInfo::creationTime).orElse(null));
        }
        return input.build();
    }

    private static boolean isRaw(final String fileName, final String mimeType) {
        return RawFormats.mimeTypeFor(fileName).isPresent()
                || RawFormats.MIME_BY_EXTENSION.containsValue(mimeType.toLowerCase(Locale.ROOT));
    }

    public ExtractedPhotoMetadata photoMetadata(final Path file) {
        return photoMetadata.extract(file);
    }

    public Description describe(final Input input) throws IOException {
        final MediaKind kind = MediaKind.fromMimeType(input.mimeType())
                .orElseThrow(() -> new UnsupportedMediaTypeException("Only image/* and video/* files are supported"));
        final Instant now = Timestamps.now(clock);
        final UUID id = UUID.randomUUID();
        final Asset.Builder builder = Asset.builder()
                .id(id)
                .ownerId(input.ownerId())
                .checksum(input.checksum().toLowerCase(Locale.ROOT))
                .mediaKind(kind)
                .mimeType(input.mimeType().toLowerCase(Locale.ROOT))
                .originalFileName(input.fileName())
                .sizeBytes(Files.size(input.file()))
                .createdAt(now);

        LocalDateTime exifLocal = null;
        ZoneOffset exifOffset = null;
        CaptureDates.Fallback fallbackDate = null;
        Instant mediaInstant = null;
        Long durationMs = null;
        switch (kind) {
            case PHOTO -> {
                final ExtractedPhotoMetadata photo = photoMetadata.extract(input.file(), isRaw(input.fileName(), input.mimeType()));
                builder.width(photo.width()).height(photo.height())
                        .cameraMake(photo.cameraMake()).cameraModel(photo.cameraModel())
                        .latitude(photo.latitude()).longitude(photo.longitude())
                        .rating(photo.rating());
                exifLocal = photo.takenAtLocal();
                exifOffset = photo.takenAtOffset();
                fallbackDate = photo.fallbackDate();
            }
            case VIDEO -> {
                final VideoInfo video = videoProbe.probe(input.file()).orElse(VideoInfo.UNKNOWN);
                builder.width(video.width()).height(video.height()).durationMs(video.durationMs())
                        .latitude(video.latitude()).longitude(video.longitude());
                mediaInstant = video.creationTime();
                durationMs = video.durationMs();
            }
        }

        final CaptureTimeResolver.CaptureTime captured = CaptureTimeResolver.resolve(CaptureTimeResolver.Input.builder()
                .embeddedLocal(exifLocal)
                .embeddedOffset(exifOffset)
                .embeddedInstant(mediaInstant)
                .fallback(fallbackDate)
                .fileName(input.fileName())
                .hint(input.takenAtHint())
                .zone(input.zone())
                .fileModified(Files.getLastModifiedTime(input.file()).toInstant())
                .build(), now);
        final LocalDateTime takenAtLocal = captured.takenAtLocal();
        builder.takenAt(captured.takenAt()).takenAtLocal(takenAtLocal);
        return Description.builder()
                .assetBuilder(builder)
                .id(id)
                .kind(kind)
                .takenAtLocal(takenAtLocal)
                .durationMs(durationMs)
                .build();
    }
}
