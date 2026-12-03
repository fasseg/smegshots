package net.objecthunter.smegshots.edit;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

import net.objecthunter.smegshots.asset.Asset;
import net.objecthunter.smegshots.asset.AssetSource;
import net.objecthunter.smegshots.library.LibraryPaths;
import net.objecthunter.smegshots.media.StorageLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Where an asset's current content lives, and cleanup of its edit files. */
@Component
public class EditFiles {

    private static final Logger log = LoggerFactory.getLogger(EditFiles.class);

    private final AssetEditRepository edits;
    private final StorageLayout storage;
    private final LibraryPaths libraryPaths;
    private final EditLocks locks;

    public EditFiles(final AssetEditRepository edits, final StorageLayout storage, final LibraryPaths libraryPaths, final EditLocks locks) {
        this.edits = edits;
        this.storage = storage;
        this.libraryPaths = libraryPaths;
        this.locks = locks;
    }

    /** The untouched original file. */
    public Path original(final Asset asset) {
        return asset.getSource() == AssetSource.EXTERNAL
                ? libraryPaths.resolve(asset.getLibraryId(), asset.getOriginalPath())
                : storage.resolve(asset.getOriginalPath());
    }

    /** What derivatives are made from: the saved edit when edited, the original otherwise. */
    public Path effectiveSource(final Asset asset) {
        return edited(asset).orElseGet(() -> original(asset));
    }

    /** Like {@link #effectiveSource(Asset)} with the original's location given (e.g. a library file that moved). */
    public Path effectiveSource(final Asset asset, final Path original) {
        return edited(asset).orElse(original);
    }

    /** The saved edit's JPEG, when the asset is edited. */
    public Optional<Path> edited(final Asset asset) {
        if (!asset.isEdited()) {
            return Optional.empty();
        }
        return edits.findById(asset.getId()).map(edit -> storage.resolve(edit.getFilePath()));
    }

    /** Drops the edit row and every edit file of an asset that became a tombstone. */
    public void discard(final Asset asset) {
        discard(asset.getOwnerId(), asset.getId());
    }

    public void discard(final UUID ownerId, final UUID assetId) {
        final ReentrantLock lock = locks.of(assetId);
        lock.lock();
        try {
            edits.findById(assetId).ifPresent(edits::delete);
            deleteEditFiles(ownerId, assetId, null);
        } finally {
            lock.unlock();
        }
    }

    /** Deletes the asset's saved edit JPEGs except {@code keep} (may be null). */
    void deleteEditFiles(final UUID ownerId, final UUID assetId, final Path keep) {
        final Path dir = storage.editsDir(ownerId);
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, assetId + "-v*.jpg")) {
            for (final Path file : files) {
                if (keep == null || !file.equals(keep)) {
                    delete(file);
                }
            }
        } catch (final IOException e) {
            log.warn("Could not list edits of asset {}: {}", assetId, e.getMessage());
        }
    }

    static void delete(final Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (final IOException e) {
            log.warn("Could not delete {}: {}", file, e.getMessage());
        }
    }
}
