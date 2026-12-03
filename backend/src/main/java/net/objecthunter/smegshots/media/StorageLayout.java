package net.objecthunter.smegshots.media;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

import net.objecthunter.smegshots.config.SmegshotsProperties;
import org.springframework.stereotype.Component;

/** Maps assets to files below the storage root. Originals keep their bytes; derivatives are JPEG. */
@Component
public class StorageLayout {

    private final Path root;

    public StorageLayout(final SmegshotsProperties properties) throws IOException {
        this.root = properties.storage().root().toAbsolutePath().normalize();
        Files.createDirectories(root.resolve("tmp"));
        Files.createDirectories(uploadsDir());
    }

    public Path root() {
        return root;
    }

    public Path newTempFile() throws IOException {
        return Files.createTempFile(root.resolve("tmp"), "upload-", ".part");
    }

    /** Part files of resumable uploads; same filesystem as originals so the final move is atomic. */
    public Path uploadsDir() {
        return root.resolve("tmp").resolve("uploads");
    }

    public Path uploadPartPath(final UUID sessionId) {
        return uploadsDir().resolve(sessionId + ".part");
    }

    public String relativeOriginalPath(final UUID ownerId, final LocalDateTime takenAtLocal, final UUID assetId, final String extension) {
        return String.format(Locale.ROOT, "originals/%s/%04d/%02d/%s.%s",
                ownerId, takenAtLocal.getYear(), takenAtLocal.getMonthValue(), assetId, extension);
    }

    public Path resolve(final String relativePath) {
        final Path resolved = root.resolve(relativePath).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("Path escapes storage root: " + relativePath);
        }
        return resolved;
    }

    public Path thumbnailPath(final UUID ownerId, final UUID assetId) {
        return root.resolve("derivatives").resolve(ownerId.toString()).resolve(assetId + "-thumb.jpg");
    }

    /** TV-sized JPEG for casting, rendered on first request. */
    public Path tvPath(final UUID ownerId, final UUID assetId) {
        return root.resolve("derivatives").resolve(ownerId.toString()).resolve(assetId + "-tv.jpg");
    }

    public Path previewPath(final UUID ownerId, final UUID assetId) {
        return root.resolve("derivatives").resolve(ownerId.toString()).resolve(assetId + "-preview.jpg");
    }

    /** Saved edit of content version {@code version}, relative to the root. */
    public String relativeEditPath(final UUID ownerId, final UUID assetId, final int version) {
        return "edits/" + ownerId + "/" + assetId + "-v" + version + ".jpg";
    }

    /** Directory holding an owner's saved edits. */
    public Path editsDir(final UUID ownerId) {
        return root.resolve("edits").resolve(ownerId.toString());
    }

    /** Upright JPEG a RAW file is edited from, extracted on first request. */
    public Path editSourcePath(final UUID ownerId, final UUID assetId) {
        return root.resolve("derivatives").resolve(ownerId.toString()).resolve(assetId + "-editsrc.jpg");
    }
}
