package net.objecthunter.smegshots.edit;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.Metadata;
import com.drew.metadata.MetadataException;
import com.drew.metadata.exif.ExifDirectoryBase;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.jpeg.JpegDirectory;
import net.objecthunter.smegshots.asset.Asset;
import net.objecthunter.smegshots.asset.AssetDto;
import net.objecthunter.smegshots.asset.AssetRepository;
import net.objecthunter.smegshots.asset.AssetStatus;
import net.objecthunter.smegshots.asset.StoredFile;
import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.error.BadRequestException;
import net.objecthunter.smegshots.error.ConflictException;
import net.objecthunter.smegshots.error.ContentTooLargeException;
import net.objecthunter.smegshots.error.InsufficientStorageException;
import net.objecthunter.smegshots.error.NotFoundException;
import net.objecthunter.smegshots.error.UnsupportedMediaTypeException;
import net.objecthunter.smegshots.media.DerivativeService;
import net.objecthunter.smegshots.media.MediaKind;
import net.objecthunter.smegshots.media.RawFormats;
import net.objecthunter.smegshots.media.StorageLayout;
import net.objecthunter.smegshots.sharing.AccessPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Saves, reverts and serves photo edits. Mutations and the recipe are owner-only (partners and tombstones are 404);
 * the edited image itself is readable by whoever may read the asset.
 */
@Service
public class AssetEditService {

    private static final Logger log = LoggerFactory.getLogger(AssetEditService.class);
    static final long MAX_IMAGE_BYTES = 100L * 1024 * 1024;
    static final long MAX_PIXELS = 100_000_000L;
    static final int MAX_RECIPE_BYTES = 1024 * 1024;
    private static final long DISK_HEADROOM_BYTES = 1024L * 1024 * 1024;

    private final AssetRepository assets;
    private final AssetEditRepository edits;
    private final EditFiles files;
    private final EditLocks locks;
    private final DerivativeService derivatives;
    private final StorageLayout storage;
    private final AccessPolicy accessPolicy;
    private final TransactionTemplate transactions;
    private final JsonMapper json;
    private final Clock clock;

    public AssetEditService(
            final AssetRepository assets,
            final AssetEditRepository edits,
            final EditFiles files,
            final EditLocks locks,
            final DerivativeService derivatives,
            final StorageLayout storage,
            final AccessPolicy accessPolicy,
            final TransactionTemplate transactions,
            final JsonMapper json,
            final Clock clock) {
        this.assets = assets;
        this.edits = edits;
        this.files = files;
        this.locks = locks;
        this.derivatives = derivatives;
        this.storage = storage;
        this.accessPolicy = accessPolicy;
        this.transactions = transactions;
        this.json = json;
        this.clock = clock;
    }

    /** Width and height as displayed. */
    private record Dimensions(int width, int height) {
    }

    // ---------------------------------------------------------------- reads

    public AssetEditDto get(final UUID ownerId, final UUID assetId) {
        return transactions.execute(status -> {
            final Asset asset = ownAsset(ownerId, assetId);
            final AssetEdit edit = asset.isEdited() ? edits.findById(assetId).orElse(null) : null;
            if (edit == null) {
                throw new NotFoundException("Asset is not edited");
            }
            return AssetEditDto.of(asset, edit);
        });
    }

    /** The edited full-size JPEG, for anyone who may read the asset. */
    public StoredFile image(final UUID viewer, final UUID assetId) {
        return transactions.execute(status -> {
            final Asset asset = accessPolicy.readableAsset(viewer, assetId);
            final AssetEdit edit = asset.isEdited() ? edits.findById(assetId).orElse(null) : null;
            if (edit == null) {
                throw new NotFoundException("Asset is not edited");
            }
            return StoredFile.versioned(storage.resolve(edit.getFilePath()), "image/jpeg", baseName(asset) + "-edited.jpg", asset);
        });
    }

    /** What clients edit from: a RAW file's largest embedded JPEG made upright, otherwise the original bytes. */
    public StoredFile source(final UUID ownerId, final UUID assetId) throws IOException {
        final Asset asset = transactions.execute(status -> ownAsset(ownerId, assetId));
        if (asset.getMediaKind() != MediaKind.PHOTO) {
            throw new BadRequestException("Only photos can be edited");
        }
        final Path original = files.original(asset);
        if (!RawFormats.isRaw(original) && !RawFormats.isRawMimeType(asset.getMimeType())) {
            return StoredFile.immutable(original, asset.getMimeType(), asset.getOriginalFileName());
        }
        final Path cached = storage.editSourcePath(asset.getOwnerId(), asset.getId());
        if (!Files.isReadable(cached) && !derivatives.renderEditSource(original, cached)) {
            throw new NotFoundException("No embedded JPEG in this RAW file");
        }
        return StoredFile.immutable(cached, "image/jpeg", baseName(asset) + ".jpg");
    }

    // ---------------------------------------------------------------- save

    /** Stores a client-rendered JPEG plus its recipe as the asset's current content; the last writer wins. */
    public AssetDto save(
            final UUID ownerId,
            final UUID assetId,
            final String recipe,
            final long declaredSize,
            final InputStream image) throws IOException {
        requireEditable(transactions.execute(status -> ownAsset(ownerId, assetId)));
        validateRecipe(recipe);
        if (declaredSize > MAX_IMAGE_BYTES) {
            throw new ContentTooLargeException("Edited image exceeds " + MAX_IMAGE_BYTES + " bytes");
        }
        requireDiskSpace(Math.max(declaredSize, 0));
        final ReentrantLock lock = locks.of(assetId);
        lock.lock();
        try {
            final Path temp = storage.newTempFile();
            try {
                final long size = copyLimited(image, temp);
                requireJpeg(temp);
                final Dimensions dimensions = dimensions(temp);
                final Asset current = transactions.execute(status -> ownAsset(ownerId, assetId));
                requireEditable(current);
                return install(current, recipe, temp, size, dimensions);
            } finally {
                Files.deleteIfExists(temp);
            }
        } finally {
            lock.unlock();
        }
    }

    /** Under the lock: file, derivatives, then the row; anything failing restores the previous state. */
    private AssetDto install(final Asset current, final String recipe, final Path temp, final long size, final Dimensions dimensions)
            throws IOException {
        final UUID ownerId = current.getOwnerId();
        final UUID assetId = current.getId();
        final Path previousSource = files.effectiveSource(current);
        final String relative = storage.relativeEditPath(ownerId, assetId, current.getContentVersion() + 1);
        final Path target = storage.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        final DerivativeService.Staged staged;
        try {
            staged = derivatives.stage(DerivativeService.Request.builder()
                    .ownerId(ownerId)
                    .assetId(assetId)
                    .kind(MediaKind.PHOTO)
                    .original(target)
                    .durationMs(null)
                    .build());
        } catch (final IOException | RuntimeException e) {
            EditFiles.delete(target);
            throw new BadRequestException("Edited image cannot be decoded");
        }
        final Instant now = Timestamps.now(clock);
        final AssetDto saved;
        try {
            derivatives.install(staged);
            derivatives.deleteTv(ownerId, assetId);
            saved = transactions.execute(status -> {
                final Asset managed = assets.findById(assetId)
                        .filter(asset -> asset.getStatus() != AssetStatus.DELETED)
                        .orElseThrow(() -> new NotFoundException("Asset not found"));
                if (managed.getStatus() == AssetStatus.TRASHED) {
                    throw new ConflictException("Asset is in the trash");
                }
                final AssetEdit fresh = AssetEdit.builder()
                        .assetId(assetId)
                        .recipe(recipe)
                        .filePath(relative)
                        .sizeBytes(size)
                        .width(dimensions.width())
                        .height(dimensions.height())
                        .now(now)
                        .build();
                final Optional<AssetEdit> existing = edits.findById(assetId);
                if (existing.isPresent()) {
                    existing.get().replace(fresh);
                } else {
                    edits.save(fresh);
                }
                managed.applyEdit(dimensions.width(), dimensions.height(), now);
                managed.markThumbnail(true);
                return AssetDto.from(managed);
            });
        } catch (final IOException | RuntimeException e) {
            EditFiles.delete(target);
            restoreDerivatives(current, previousSource);
            throw e;
        }
        // A cast image rendered meanwhile may show the previous content.
        derivatives.deleteTv(ownerId, assetId);
        files.deleteEditFiles(ownerId, assetId, target);
        return saved;
    }

    // ---------------------------------------------------------------- revert

    /** Back to the original; idempotent (not edited: unchanged, no version bump). */
    public AssetDto revert(final UUID ownerId, final UUID assetId) {
        final ReentrantLock lock = locks.of(assetId);
        lock.lock();
        try {
            final Asset asset = transactions.execute(status -> ownAsset(ownerId, assetId));
            if (!asset.isEdited()) {
                return AssetDto.from(asset);
            }
            final Path editedSource = files.effectiveSource(asset);
            derivatives.deleteTv(ownerId, assetId);
            final boolean thumbnail = derivatives.generate(DerivativeService.Request.builder()
                    .ownerId(ownerId)
                    .assetId(assetId)
                    .kind(asset.getMediaKind())
                    .original(files.original(asset))
                    .durationMs(asset.getDurationMs())
                    .build());
            final Instant now = Timestamps.now(clock);
            final AssetDto reverted;
            try {
                reverted = transactions.execute(status -> {
                    final Asset managed = assets.findById(assetId).orElseThrow(() -> new NotFoundException("Asset not found"));
                    edits.findById(assetId).ifPresent(edits::delete);
                    managed.clearEdit(now);
                    managed.markThumbnail(thumbnail);
                    return AssetDto.from(managed);
                });
            } catch (final RuntimeException e) {
                restoreDerivatives(asset, editedSource);
                throw e;
            }
            derivatives.deleteTv(ownerId, assetId);
            files.deleteEditFiles(ownerId, assetId, null);
            return reverted;
        } finally {
            lock.unlock();
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Own asset (hidden ones too), not a tombstone; 404 otherwise (also for partners). */
    private Asset ownAsset(final UUID ownerId, final UUID assetId) {
        return assets.findByIdAndOwnerId(assetId, ownerId)
                .filter(asset -> asset.getStatus() != AssetStatus.DELETED)
                .orElseThrow(() -> new NotFoundException("Asset not found"));
    }

    private static void requireEditable(final Asset asset) {
        if (asset.getStatus() == AssetStatus.TRASHED) {
            throw new ConflictException("Asset is in the trash");
        }
        if (!asset.isEditable()) {
            throw new BadRequestException("This asset cannot be edited");
        }
    }

    /** A JSON object of at most 1 MiB with an integer {@code version}. */
    private void validateRecipe(final String recipe) {
        if (recipe == null || recipe.getBytes(StandardCharsets.UTF_8).length > MAX_RECIPE_BYTES) {
            throw new BadRequestException("Recipe missing or larger than " + MAX_RECIPE_BYTES + " bytes");
        }
        final JsonNode node;
        try {
            node = json.readTree(recipe);
        } catch (final JacksonException e) {
            throw new BadRequestException("Recipe is not valid JSON");
        }
        final JsonNode version = node == null || !node.isObject() ? null : node.get("version");
        if (version == null || !version.isIntegralNumber() || !version.canConvertToInt()) {
            throw new BadRequestException("Recipe must be a JSON object with an integer \"version\"");
        }
    }

    private void requireDiskSpace(final long size) throws IOException {
        final long usable = Files.getFileStore(storage.root()).getUsableSpace();
        if (usable - DISK_HEADROOM_BYTES < size) {
            throw new InsufficientStorageException("Not enough free space on the server for " + size + " bytes");
        }
    }

    private static long copyLimited(final InputStream in, final Path target) throws IOException {
        final byte[] buffer = new byte[64 * 1024];
        long total = 0;
        try (OutputStream out = Files.newOutputStream(target)) {
            int read;
            while ((read = in.read(buffer)) >= 0) {
                total += read;
                if (total > MAX_IMAGE_BYTES) {
                    throw new ContentTooLargeException("Edited image exceeds " + MAX_IMAGE_BYTES + " bytes");
                }
                out.write(buffer, 0, read);
            }
        }
        return total;
    }

    private static void requireJpeg(final Path file) throws IOException {
        final byte[] head = new byte[3];
        final int read;
        try (InputStream in = Files.newInputStream(file)) {
            read = in.readNBytes(head, 0, head.length);
        }
        if (read < 3 || (head[0] & 0xFF) != 0xFF || (head[1] & 0xFF) != 0xD8 || (head[2] & 0xFF) != 0xFF) {
            throw new UnsupportedMediaTypeException("The edited image must be a JPEG");
        }
    }

    /** Frame size from the JPEG header, swapped for EXIF orientations that rotate by 90 degrees; 400 when unreadable or too large. */
    private static Dimensions dimensions(final Path file) {
        try {
            final Metadata metadata = ImageMetadataReader.readMetadata(file.toFile());
            final JpegDirectory jpeg = metadata.getFirstDirectoryOfType(JpegDirectory.class);
            if (jpeg == null) {
                throw new BadRequestException("Edited image cannot be decoded");
            }
            final int width = jpeg.getImageWidth();
            final int height = jpeg.getImageHeight();
            if (width <= 0 || height <= 0) {
                throw new BadRequestException("Edited image cannot be decoded");
            }
            if ((long) width * height > MAX_PIXELS) {
                throw new BadRequestException("Edited image exceeds " + MAX_PIXELS + " pixels");
            }
            final ExifIFD0Directory ifd0 = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
            final int orientation = ifd0 != null && ifd0.containsTag(ExifDirectoryBase.TAG_ORIENTATION)
                    ? ifd0.getInt(ExifDirectoryBase.TAG_ORIENTATION)
                    : 1;
            return orientation >= 5 && orientation <= 8 ? new Dimensions(height, width) : new Dimensions(width, height);
        } catch (final ImageProcessingException | IOException | MetadataException e) {
            throw new BadRequestException("Edited image cannot be decoded");
        }
    }

    /** After a failed save or revert: derivatives back from what is still the effective source, unless the asset is gone. */
    private void restoreDerivatives(final Asset asset, final Path source) {
        final boolean alive = Boolean.TRUE.equals(transactions.execute(status -> assets.findById(asset.getId())
                .map(found -> found.getStatus() != AssetStatus.DELETED)
                .orElse(false)));
        if (!alive) {
            return;
        }
        final MediaKind kind = source.equals(files.original(asset)) ? asset.getMediaKind() : MediaKind.PHOTO;
        if (!derivatives.generate(DerivativeService.Request.builder()
                .ownerId(asset.getOwnerId())
                .assetId(asset.getId())
                .kind(kind)
                .original(source)
                .durationMs(asset.getDurationMs())
                .build())) {
            log.warn("Could not restore derivatives of asset {} after a failed edit change", asset.getId());
        }
        derivatives.deleteTv(asset.getOwnerId(), asset.getId());
    }

    /** "IMG_1.HEIC" -> "IMG_1". */
    static String baseName(final Asset asset) {
        final String name = asset.getOriginalFileName();
        final int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
