package net.objecthunter.smegshots.media;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import javax.imageio.ImageIO;

import net.objecthunter.smegshots.config.SmegshotsProperties;
import net.coobird.thumbnailator.Thumbnails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Generates a preview (large) and a thumbnail (small) JPEG for an original. */
@Component
public class DerivativeService {

    private static final Logger log = LoggerFactory.getLogger(DerivativeService.class);
    private static final Duration FFMPEG_TIMEOUT = Duration.ofMinutes(2);
    private static final long FRAME_OFFSET_CAP_MS = 1000L;
    private static final float TV_QUALITY = 0.95f;
    private static final float EDIT_SOURCE_QUALITY = 0.95f;
    /** Full-resolution decodes are large (a 24 MP source is ~70 MB); two at a time bounds the memory. */
    private static final java.util.concurrent.Semaphore TV_RENDERS = new java.util.concurrent.Semaphore(2);

    private final StorageLayout storage;
    private final CommandRunner commandRunner;
    private final RawPreviewExtractor rawPreviews;
    private final PhotoMetadataExtractor photoMetadata;
    private final String ffmpegPath;
    private final int thumbnailSize;
    private final int previewSize;
    private final int tvWidth;
    private final int tvHeight;

    public DerivativeService(
            final StorageLayout storage,
            final CommandRunner commandRunner,
            final RawPreviewExtractor rawPreviews,
            final PhotoMetadataExtractor photoMetadata,
            final SmegshotsProperties properties) {
        this.storage = storage;
        this.commandRunner = commandRunner;
        this.rawPreviews = rawPreviews;
        this.photoMetadata = photoMetadata;
        this.ffmpegPath = properties.media().ffmpegPath();
        this.thumbnailSize = properties.media().thumbnailSize();
        this.previewSize = properties.media().previewSize();
        this.tvWidth = properties.media().tvWidth();
        this.tvHeight = properties.media().tvHeight();
    }

    public record Request(UUID ownerId, UUID assetId, MediaKind kind, Path original, Long durationMs) {

        public static Builder builder() {
            return new Builder();
        }

        public static final class Builder {
            private UUID ownerId;
            private UUID assetId;
            private MediaKind kind;
            private Path original;
            private Long durationMs;

            private Builder() {
            }

            public Builder ownerId(final UUID value) {
                this.ownerId = value;
                return this;
            }

            public Builder assetId(final UUID value) {
                this.assetId = value;
                return this;
            }

            public Builder kind(final MediaKind value) {
                this.kind = value;
                return this;
            }

            public Builder original(final Path value) {
                this.original = value;
                return this;
            }

            public Builder durationMs(final Long value) {
                this.durationMs = value;
                return this;
            }

            public Request build() {
                return new Request(ownerId, assetId, kind, original, durationMs);
            }
        }
    }

    /** Preview and thumbnail rendered into temporary files next to their targets, not yet visible. */
    public record Staged(Path preview, Path thumbnail, Path previewTarget, Path thumbnailTarget) {
    }

    /** Returns true when both derivatives exist afterwards; failures are logged, never thrown. */
    public boolean generate(final Request request) {
        return tryGenerate(request) == null;
    }

    /**
     * Like {@link #generate} but returns null on success and a readable reason on failure. Files are replaced atomically,
     * so readers never see a half-written derivative; on failure both are removed.
     */
    public String tryGenerate(final Request request) {
        try {
            install(stage(request));
            return null;
        } catch (final IOException | RuntimeException e) {
            final String reason = reason(e);
            log.warn("Could not create derivatives for asset {}: {}", request.assetId(), reason);
            delete(storage.previewPath(request.ownerId(), request.assetId()));
            delete(storage.thumbnailPath(request.ownerId(), request.assetId()));
            return reason;
        }
    }

    /** Renders both derivatives into temporary files; the current ones stay untouched. Nothing is left behind on failure. */
    public Staged stage(final Request request) throws IOException {
        final Path previewTarget = storage.previewPath(request.ownerId(), request.assetId());
        final Path thumbnailTarget = storage.thumbnailPath(request.ownerId(), request.assetId());
        final Path dir = previewTarget.getParent();
        Files.createDirectories(dir);
        // ".jpg" suffix: ffmpeg picks the output format from it.
        final Path preview = Files.createTempFile(dir, request.assetId() + "-preview-", ".part.jpg");
        final Path thumbnail = Files.createTempFile(dir, request.assetId() + "-thumb-", ".part.jpg");
        final Staged staged = new Staged(preview, thumbnail, previewTarget, thumbnailTarget);
        try {
            switch (request.kind()) {
                case PHOTO -> {
                    if (RawFormats.isRaw(request.original())) {
                        rawPreview(request.original(), preview);
                    } else {
                        writeJpeg(Thumbnails.of(request.original().toFile())
                                .size(previewSize, previewSize)
                                .outputFormat("jpg")
                                .outputQuality(0.85f), preview);
                    }
                }
                case VIDEO -> extractFrame(request, preview);
            }
            writeJpeg(Thumbnails.of(preview.toFile())
                    .size(thumbnailSize, thumbnailSize)
                    .outputFormat("jpg")
                    .outputQuality(0.8f), thumbnail);
            return staged;
        } catch (final IOException | RuntimeException e) {
            discard(staged);
            throw e;
        }
    }

    /** Atomically replaces the derivatives with staged ones. */
    public void install(final Staged staged) throws IOException {
        try {
            Files.move(staged.preview(), staged.previewTarget(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            Files.move(staged.thumbnail(), staged.thumbnailTarget(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            discard(staged);
        }
    }

    /** Drops staged files that were not installed. */
    public void discard(final Staged staged) {
        delete(staged.preview());
        delete(staged.thumbnail());
    }

    /** Removes the cast image so the next request renders it from the current content. */
    public void deleteTv(final UUID ownerId, final UUID assetId) {
        delete(storage.tvPath(ownerId, assetId));
    }

    /**
     * Writes the largest JPEG embedded in a RAW file to {@code target}, turned upright with the RAW file's orientation
     * (bytes as-is when already upright). Returns false when there is none.
     */
    public boolean renderEditSource(final Path rawOriginal, final Path target) throws IOException {
        final Optional<byte[]> jpeg = rawPreviews.largestJpeg(rawOriginal);
        if (jpeg.isEmpty()) {
            return false;
        }
        final int orientation = photoMetadata.orientation(rawOriginal);
        Files.createDirectories(target.getParent());
        final Path temp = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".part");
        try {
            if (orientation < 2 || orientation > 8) {
                Files.write(temp, jpeg.get());
            } else {
                final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(jpeg.get()));
                if (decoded == null) {
                    return false;
                }
                writeJpeg(Thumbnails.of(Orientation.apply(decoded, orientation))
                        .scale(1.0)
                        .outputFormat("jpg")
                        .outputQuality(EDIT_SOURCE_QUALITY), temp);
            }
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Encodes through a stream: toFile() would append ".jpg" to names without it. */
    private static void writeJpeg(final Thumbnails.Builder<?> builder, final Path target) throws IOException {
        try (OutputStream out = Files.newOutputStream(target)) {
            builder.toOutputStream(out);
        }
    }

    private static String reason(final Throwable e) {
        final String message = e.getMessage();
        if (message != null && message.startsWith("Cannot run program")) {
            return "required tool not installed (" + message + ")";
        }
        if (message != null && message.contains("No suitable ImageReader")) {
            return "image format not supported by the server";
        }
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    public void delete(final UUID ownerId, final UUID assetId) {
        delete(storage.previewPath(ownerId, assetId));
        delete(storage.thumbnailPath(ownerId, assetId));
        delete(storage.tvPath(ownerId, assetId));
        delete(storage.editSourcePath(ownerId, assetId));
    }

    /**
     * Renders the cast image: the best full-resolution source (a RAW file's largest embedded camera JPEG, otherwise the
     * original) turned upright, scaled into the TV box with high-quality filtering and encoded once at quality 95.
     * Returns false when no source can be decoded here (e.g. HEIC); the caller then falls back to the preview.
     */
    public boolean renderTv(final Path original, final Path target) throws IOException {
        TV_RENDERS.acquireUninterruptibly();
        try {
            final java.awt.image.BufferedImage source = tvSource(original);
            if (source == null) {
                return false;
            }
            final java.awt.image.BufferedImage upright = Orientation.apply(source, photoMetadata.orientation(original));
            Files.createDirectories(target.getParent());
            final Path temp = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".part");
            try (java.io.OutputStream out = Files.newOutputStream(temp)) {
                // Written through a stream: toFile() would append ".jpg" to the temporary name.
                final boolean fits = upright.getWidth() <= tvWidth && upright.getHeight() <= tvHeight;
                final Thumbnails.Builder<java.awt.image.BufferedImage> builder = fits
                        ? Thumbnails.of(upright).scale(1.0)
                        : Thumbnails.of(upright).size(tvWidth, tvHeight).keepAspectRatio(true);
                builder
                        .antialiasing(net.coobird.thumbnailator.resizers.configurations.Antialiasing.ON)
                        .rendering(net.coobird.thumbnailator.resizers.configurations.Rendering.QUALITY)
                        .outputFormat("jpg")
                        .outputQuality(TV_QUALITY)
                        .toOutputStream(out);
                out.close();
                Files.move(temp, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
            return true;
        } finally {
            TV_RENDERS.release();
        }
    }

    private java.awt.image.BufferedImage tvSource(final Path original) throws IOException {
        if (RawFormats.isRaw(original)) {
            final java.util.Optional<byte[]> jpeg = rawPreviews.largestJpeg(original);
            return jpeg.isEmpty() ? null : javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(jpeg.get()));
        }
        return javax.imageio.ImageIO.read(original.toFile());
    }

    /** RAW files: the camera's embedded JPEG, turned upright with the RAW file's own orientation tag. */
    private void rawPreview(final Path original, final Path preview) throws IOException {
        final RawPreviewExtractor.Preview extracted = rawPreviews.extract(original, previewSize)
                .orElseThrow(() -> new IOException("no embedded preview"));
        final BufferedImage upright = Orientation.apply(extracted.image(), photoMetadata.orientation(original));
        writeJpeg(Thumbnails.of(upright)
                .size(previewSize, previewSize)
                .outputFormat("jpg")
                .outputQuality(0.85f), preview);
    }

    private void extractFrame(final Request request, final Path preview) throws IOException {
        final long durationMs = request.durationMs() == null ? 0L : request.durationMs();
        final double offsetSeconds = Math.min(FRAME_OFFSET_CAP_MS, durationMs / 2) / 1000.0;
        final List<String> command = List.of(
                ffmpegPath, "-y", "-v", "error",
                "-ss", String.format(Locale.ROOT, "%.3f", offsetSeconds),
                "-i", request.original().toAbsolutePath().toString(),
                "-frames:v", "1",
                "-vf", "scale='min(" + previewSize + ",iw)':-2",
                "-q:v", "3",
                preview.toAbsolutePath().toString());
        final CommandResult result = commandRunner.run(command, FFMPEG_TIMEOUT);
        if (!result.success() || !Files.exists(preview) || Files.size(preview) == 0) {
            throw new IOException("ffmpeg exit " + result.exitCode() + ": " + result.output().strip());
        }
    }

    private static void delete(final Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (final IOException e) {
            log.warn("Could not delete {}: {}", path, e.getMessage());
        }
    }
}
