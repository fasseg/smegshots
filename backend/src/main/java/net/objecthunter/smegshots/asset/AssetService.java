package net.objecthunter.smegshots.asset;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import net.objecthunter.smegshots.common.Checksums;
import net.objecthunter.smegshots.common.Cursor;
import net.objecthunter.smegshots.common.PageDto;
import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.config.SmegshotsProperties;
import net.objecthunter.smegshots.edit.EditFiles;
import net.objecthunter.smegshots.error.BadRequestException;
import net.objecthunter.smegshots.error.NotFoundException;
import net.objecthunter.smegshots.error.UnsupportedMediaTypeException;
import net.objecthunter.smegshots.library.LibraryPaths;
import net.objecthunter.smegshots.media.DerivativeService;
import net.objecthunter.smegshots.media.MediaKind;
import net.objecthunter.smegshots.media.StorageLayout;
import net.objecthunter.smegshots.sharing.AccessPolicy;
import net.objecthunter.smegshots.sharing.TimelineScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AssetService {

    private static final Logger log = LoggerFactory.getLogger(AssetService.class);
    private static final UUID MIN_UUID = new UUID(0L, 0L);
    private static final int PURGE_BATCH = 200;

    private final AssetRepository repository;
    private final StorageLayout storage;
    private final LibraryPaths libraryPaths;
    private final AssetDescriber describer;
    private final DerivativeService derivatives;
    private final TransactionTemplate transactions;
    private final SmegshotsProperties properties;
    private final AccessPolicy accessPolicy;
    private final EditFiles editFiles;
    private final Clock clock;

    public AssetService(
            final AssetRepository repository,
            final StorageLayout storage,
            final LibraryPaths libraryPaths,
            final AssetDescriber describer,
            final DerivativeService derivatives,
            final TransactionTemplate transactions,
            final SmegshotsProperties properties,
            final AccessPolicy accessPolicy,
            final EditFiles editFiles,
            final Clock clock) {
        this.repository = repository;
        this.storage = storage;
        this.libraryPaths = libraryPaths;
        this.describer = describer;
        this.derivatives = derivatives;
        this.transactions = transactions;
        this.properties = properties;
        this.accessPolicy = accessPolicy;
        this.editFiles = editFiles;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- upload

    public UploadResult upload(final UUID ownerId, final UploadMetadata rawMetadata, final InputStream content) throws IOException {
        final UploadMetadata metadata = rawMetadata.withEffectiveMimeType();
        requireMediaKind(metadata);
        final Path temp = storage.newTempFile();
        try {
            final String checksum = writeAndHash(content, temp);
            if (!checksum.equalsIgnoreCase(metadata.checksum())) {
                throw new BadRequestException("Checksum mismatch: content hashes to " + checksum);
            }
            return ingest(ownerId, metadata, temp, checksum);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /**
     * Media kind of metadata that already went through {@link UploadMetadata#withEffectiveMimeType()}; 415 otherwise,
     * also for image types that are documents (SVG), which a browser would run scripts from.
     */
    public static MediaKind requireMediaKind(final UploadMetadata metadata) {
        final MediaKind kind = MediaKind.fromMimeType(metadata.mimeType())
                .orElseThrow(() -> new UnsupportedMediaTypeException("Only image/* and video/* uploads are accepted"));
        if (!MediaKind.isPlainMedia(metadata.mimeType())) {
            throw new UnsupportedMediaTypeException("SVG and other document formats are not accepted, only photos and videos");
        }
        return kind;
    }

    /**
     * Stores a fully written temp file whose SHA-256 is {@code checksum}. New content is moved into the originals;
     * otherwise the temp file is left in place and the caller removes it.
     */
    public UploadResult ingest(final UUID ownerId, final UploadMetadata metadata, final Path temp, final String checksum)
            throws IOException {
        final MediaKind kind = requireMediaKind(metadata);
        final Optional<Asset> existing = repository.findByOwnerIdAndChecksum(ownerId, checksum);
        if (existing.isPresent()) {
            return UploadResult.existing(existing.get());
        }
        final AssetDescriber.Description description = describer.describe(AssetDescriber.Input.builder()
                .ownerId(ownerId)
                .file(temp)
                .fileName(metadata.fileName())
                .mimeType(metadata.mimeType())
                .checksum(checksum)
                .takenAtHint(metadata.takenAt())
                .zone(metadata.zone())
                .build());
        final String extension = MediaKind.extensionFor(metadata.fileName(), metadata.mimeType());
        final Asset asset = description.assetBuilder()
                .deviceId(metadata.deviceId())
                .deviceAssetId(metadata.deviceAssetId())
                .source(AssetSource.UPLOAD)
                .originalPath(storage.relativeOriginalPath(ownerId, description.takenAtLocal(), description.id(), extension))
                .build();
        final Path original = storage.resolve(asset.getOriginalPath());
        Files.createDirectories(original.getParent());
        Files.move(temp, original, StandardCopyOption.ATOMIC_MOVE);
        asset.markThumbnail(derivatives.generate(DerivativeService.Request.builder()
                .ownerId(ownerId)
                .assetId(asset.getId())
                .kind(kind)
                .original(original)
                .durationMs(description.durationMs())
                .build()));
        try {
            return UploadResult.created(transactions.execute(status -> repository.saveAndFlush(asset)));
        } catch (final DataIntegrityViolationException e) {
            // Lost a race against a concurrent upload of the same content.
            deleteFiles(asset.getOwnerId(), asset.getId(), original);
            final Asset winner = repository.findByOwnerIdAndChecksum(ownerId, checksum)
                    .orElseThrow(() -> e);
            return UploadResult.existing(winner);
        }
    }

    private static String writeAndHash(final InputStream content, final Path target) throws IOException {
        final MessageDigest digest = Checksums.sha256();
        try (DigestInputStream in = new DigestInputStream(content, digest);
             OutputStream out = Files.newOutputStream(target)) {
            in.transferTo(out);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    // ---------------------------------------------------------------- queries

    @Transactional(readOnly = true)
    public CheckResponse check(final UUID ownerId, final Collection<String> checksums) {
        final List<String> normalized = checksums.stream().map(c -> c.toLowerCase(Locale.ROOT)).distinct().toList();
        final List<CheckResponse.Match> matches = repository.findAllByOwnerIdAndChecksumIn(ownerId, normalized).stream()
                .map(asset -> new CheckResponse.Match(asset.getChecksum(), asset.getId(), asset.getStatus()))
                .toList();
        return new CheckResponse(matches);
    }

    /** Own (hidden ones too) or partner-shared asset per {@link AccessPolicy}. */
    @Transactional(readOnly = true)
    public Asset get(final UUID viewer, final UUID assetId) {
        return accessPolicy.readableAsset(viewer, assetId);
    }

    @Transactional(readOnly = true)
    public AssetDto describe(final UUID viewer, final UUID assetId) {
        return views(viewer, List.of(get(viewer, assetId))).getFirst();
    }

    /** DTOs as {@code viewer} sees them, with owner names filled in for shared assets. */
    @Transactional(readOnly = true)
    public List<AssetDto> views(final UUID viewer, final List<Asset> assets) {
        final Set<UUID> foreign = assets.stream()
                .map(Asset::getOwnerId)
                .filter(owner -> !owner.equals(viewer))
                .collect(Collectors.toUnmodifiableSet());
        final Map<UUID, String> names = accessPolicy.ownerNames(foreign);
        return assets.stream().map(asset -> AssetDto.forViewer(asset, viewer, names)).toList();
    }

    /**
     * Timeline page. Exactly one of the positions applies: {@code cursor} continues older, {@code newerThan} continues
     * newer (items still newest first), {@code day} starts at the newest item of that local day or before it; none
     * starts at the top. Pages opened in the middle carry a {@code prevCursor} towards newer items.
     */
    @Transactional(readOnly = true)
    public PageDto<AssetDto> timeline(
            final TimelineScope scope,
            final String cursor,
            final String newerThan,
            final java.time.LocalDate day,
            final int limit,
            final RatingFilter rating,
            final MediaKindFilter kind,
            final OriginFilter origin) {
        final UUID viewer = scope.viewer();
        final Set<UUID> owners = scope.owners();
        final boolean hidden = scope.hidden();
        final boolean includeHidden = scope.includeHidden();
        final Pageable pageable = Pageable.ofSize(limit + 1);
        if (newerThan != null) {
            final Cursor decoded = Cursor.decode(newerThan);
            final List<Asset> ascending = repository.timelineNewer(viewer, owners, AssetStatus.ACTIVE, hidden, includeHidden,
                    rating.minRating(), rating.unratedOnly(), kind.kinds(),
                    origin.uploadsOnly(), origin.libraryOnly(), origin.libraryId(), decoded.timestamp(), decoded.id(), pageable);
            final boolean more = ascending.size() > limit;
            final List<Asset> slice = new ArrayList<>(more ? ascending.subList(0, limit) : ascending);
            java.util.Collections.reverse(slice);
            final String prev = more && !slice.isEmpty() ? new Cursor(slice.getFirst().getTakenAt(), slice.getFirst().getId()).encode() : null;
            final String next = slice.isEmpty() ? null : new Cursor(slice.getLast().getTakenAt(), slice.getLast().getId()).encode();
            return new PageDto<>(views(viewer, slice), next, prev);
        }
        if (day != null) {
            final List<Asset> anchor = repository.timelineAnchor(viewer, owners, AssetStatus.ACTIVE, hidden, includeHidden,
                    rating.minRating(), rating.unratedOnly(), kind.kinds(),
                    origin.uploadsOnly(), origin.libraryOnly(), origin.libraryId(), day.plusDays(1).atStartOfDay(), Pageable.ofSize(1));
            if (anchor.isEmpty()) {
                return new PageDto<>(List.of(), null, null);
            }
            final Asset first = anchor.getFirst();
            final List<Asset> rest = repository.timelinePageAfter(viewer, owners, AssetStatus.ACTIVE, hidden, includeHidden,
                    rating.minRating(), rating.unratedOnly(), kind.kinds(),
                    origin.uploadsOnly(), origin.libraryOnly(), origin.libraryId(), first.getTakenAt(), first.getId(), Pageable.ofSize(limit));
            final List<Asset> rows = new ArrayList<>(rest.size() + 1);
            rows.add(first);
            rows.addAll(rest);
            final PageDto<AssetDto> page = page(viewer, rows, limit, asset -> new Cursor(asset.getTakenAt(), asset.getId()));
            return new PageDto<>(page.items(), page.nextCursor(), new Cursor(first.getTakenAt(), first.getId()).encode());
        }
        final List<Asset> rows;
        if (cursor == null) {
            rows = repository.timelineFirstPage(viewer, owners, AssetStatus.ACTIVE, hidden, includeHidden,
                    rating.minRating(), rating.unratedOnly(), kind.kinds(),
                    origin.uploadsOnly(), origin.libraryOnly(), origin.libraryId(), pageable);
        } else {
            final Cursor decoded = Cursor.decode(cursor);
            rows = repository.timelinePageAfter(viewer, owners, AssetStatus.ACTIVE, hidden, includeHidden,
                    rating.minRating(), rating.unratedOnly(), kind.kinds(),
                    origin.uploadsOnly(), origin.libraryOnly(), origin.libraryId(), decoded.timestamp(), decoded.id(), pageable);
        }
        return page(viewer, rows, limit, asset -> new Cursor(asset.getTakenAt(), asset.getId()));
    }

    /** Local capture days that have assets (same filters as the timeline), newest first. */
    @Transactional(readOnly = true)
    public List<DayCount> timelineDays(
            final TimelineScope scope, final RatingFilter rating, final MediaKindFilter kind, final OriginFilter origin) {
        return repository.timelineDays(scope.viewer(), scope.owners(), scope.hidden(), scope.includeHidden(),
                        rating.minRating(), rating.unratedOnly(), kind.kindNames(),
                        origin.uploadsOnly(), origin.libraryOnly(), origin.libraryId()).stream()
                .map(row -> new DayCount(toLocalDate(row[0]), ((Number) row[1]).longValue()))
                .toList();
    }

    /** The most clusters one answer holds; a client asks for what a screen shows, far fewer. */
    private static final int MAX_MAP_CLUSTERS = 2000;

    /** The timeline's items with a position inside {@code box}, grouped by grid cell, largest group first. */
    @Transactional(readOnly = true)
    public List<MapClusterDto> mapClusters(final TimelineScope scope, final double cellLon, final double cellLat, final GeoBox box) {
        return repository.mapClusters(scope.viewer(), scope.owners(), scope.includeHidden(), cellLon, cellLat,
                        box.west(), box.south(), box.east(), box.north(), box.wraps(), MAX_MAP_CLUSTERS).stream()
                .map(row -> new MapClusterDto(
                        ((Number) row[2]).longValue(),
                        ((Number) row[3]).doubleValue(), ((Number) row[4]).doubleValue(),
                        ((Number) row[5]).doubleValue(), ((Number) row[6]).doubleValue(),
                        ((Number) row[7]).doubleValue(), ((Number) row[8]).doubleValue(),
                        (UUID) row[9], row[10] == null ? null : ((Number) row[10]).intValue()))
                .toList();
    }

    /** The timeline's items with a position inside {@code box}, newest first; pages by {@code cursor} only. */
    @Transactional(readOnly = true)
    public PageDto<AssetDto> mapItems(final TimelineScope scope, final GeoBox box, final String cursor, final int limit) {
        final RatingFilter rating = RatingFilter.ANY;
        final MediaKindFilter kind = MediaKindFilter.ALL;
        final OriginFilter origin = OriginFilter.ANY;
        final Pageable pageable = Pageable.ofSize(limit + 1);
        final List<Asset> rows;
        if (cursor == null) {
            rows = repository.placeFirstPage(scope.viewer(), scope.owners(), AssetStatus.ACTIVE, scope.hidden(), scope.includeHidden(),
                    rating.minRating(), rating.unratedOnly(), kind.kinds(),
                    origin.uploadsOnly(), origin.libraryOnly(), origin.libraryId(),
                    box.west(), box.south(), box.east(), box.north(), box.wraps(), pageable);
        } else {
            final Cursor decoded = Cursor.decode(cursor);
            rows = repository.placePageAfter(scope.viewer(), scope.owners(), AssetStatus.ACTIVE, scope.hidden(), scope.includeHidden(),
                    rating.minRating(), rating.unratedOnly(), kind.kinds(),
                    origin.uploadsOnly(), origin.libraryOnly(), origin.libraryId(),
                    box.west(), box.south(), box.east(), box.north(), box.wraps(), decoded.timestamp(), decoded.id(), pageable);
        }
        return page(scope.viewer(), rows, limit, asset -> new Cursor(asset.getTakenAt(), asset.getId()));
    }

    private static java.time.LocalDate toLocalDate(final Object value) {
        return value instanceof java.sql.Date date ? date.toLocalDate() : (java.time.LocalDate) value;
    }

    /** Hidden trashed assets only with {@code includeHidden}. */
    @Transactional(readOnly = true)
    public PageDto<AssetDto> trash(final UUID ownerId, final String cursor, final int limit, final boolean includeHidden) {
        final Pageable pageable = Pageable.ofSize(limit + 1);
        final List<Asset> rows;
        if (cursor == null) {
            rows = repository.trashFirstPage(ownerId, includeHidden, pageable);
        } else {
            final Cursor decoded = Cursor.decode(cursor);
            rows = repository.trashPageAfter(ownerId, includeHidden, decoded.timestamp(), decoded.id(), pageable);
        }
        return page(ownerId, rows, limit, asset -> new Cursor(asset.getTrashedAt(), asset.getId()));
    }

    @Transactional
    public List<AssetDto> setHidden(final UUID ownerId, final Collection<UUID> ids, final boolean hidden) {
        final Instant now = Timestamps.now(clock);
        final List<Asset> assets = repository.findAllByIdInAndOwnerId(ids, ownerId);
        assets.stream()
                .filter(a -> a.getStatus() != AssetStatus.DELETED && a.isHidden() != hidden)
                .forEach(a -> a.hide(hidden, now));
        return assets.stream().map(AssetDto::from).toList();
    }

    /** Retries derivatives for assets that have none, e.g. RAW files uploaded before RAW previews existed; edited ones from the edit. */
    public int regenerateMissingDerivatives() {
        final List<Asset> missing = transactions.execute(status -> repository.findAllByHasThumbnailFalseAndStatusNot(AssetStatus.DELETED));
        int fixed = 0;
        for (final Asset asset : missing == null ? List.<Asset>of() : missing) {
            try {
                final Path original = originalPath(asset);
                final Path source = editFiles.effectiveSource(asset, original);
                if (!Files.isReadable(source)) {
                    continue;
                }
                final boolean ok = derivatives.generate(DerivativeService.Request.builder()
                        .ownerId(asset.getOwnerId())
                        .assetId(asset.getId())
                        .kind(asset.isEdited() ? MediaKind.PHOTO : asset.getMediaKind())
                        .original(source)
                        .durationMs(asset.getDurationMs())
                        .build());
                if (!ok) {
                    continue;
                }
                final net.objecthunter.smegshots.media.ExtractedPhotoMetadata photo = asset.getMediaKind() == MediaKind.PHOTO && asset.getWidth() == null
                        ? describer.photoMetadata(original)
                        : net.objecthunter.smegshots.media.ExtractedPhotoMetadata.empty();
                final Instant now = Timestamps.now(clock);
                transactions.executeWithoutResult(status -> repository.findById(asset.getId())
                        .ifPresent(managed -> managed.derivativesReady(photo.width(), photo.height(), now)));
                fixed++;
            } catch (final RuntimeException e) {
                log.warn("Could not regenerate derivatives for asset {}: {}", asset.getId(), e.getMessage());
            }
        }
        return fixed;
    }

    /** Rates the caller's assets (0 clears), hidden ones too. External assets may be rated too. */
    @Transactional
    public List<AssetDto> setRating(final UUID ownerId, final Collection<UUID> ids, final int rating) {
        final Instant now = Timestamps.now(clock);
        final List<Asset> assets = repository.findAllByIdInAndOwnerId(ids, ownerId).stream()
                .filter(a -> a.getStatus() != AssetStatus.DELETED)
                .toList();
        assets.stream().filter(a -> a.getRating() != rating).forEach(a -> a.rate(rating, now));
        return assets.stream().map(AssetDto::from).toList();
    }

    /**
     * Every row changed since the cursor, including trashed and deleted ones, oldest change first. {@code nextCursor}
     * is the position after the last row of the page and only null when the page is empty, so clients keep their last
     * non-null cursor and stop on an empty page.
     */
    @Transactional(readOnly = true)
    public PageDto<AssetDto> changes(final UUID ownerId, final String cursor, final int limit) {
        final Cursor since = cursor == null ? new Cursor(Instant.EPOCH, MIN_UUID) : Cursor.decode(cursor);
        final List<Asset> rows = repository.changesAfter(ownerId, since.timestamp(), since.id(), Pageable.ofSize(limit));
        final String next = rows.isEmpty()
                ? null
                : new Cursor(rows.getLast().getUpdatedAt(), rows.getLast().getId()).encode();
        return new PageDto<>(views(ownerId, rows), next);
    }

    private PageDto<AssetDto> page(final UUID viewer, final List<Asset> rows, final int limit, final Function<Asset, Cursor> cursorOf) {
        final boolean hasMore = rows.size() > limit;
        final List<Asset> items = hasMore ? rows.subList(0, limit) : rows;
        final String next = hasMore ? cursorOf.apply(items.getLast()).encode() : null;
        return new PageDto<>(views(viewer, items), next);
    }

    // ---------------------------------------------------------------- files

    @Transactional(readOnly = true)
    public StoredFile original(final UUID viewer, final UUID assetId) {
        final Asset asset = get(viewer, assetId);
        return StoredFile.immutable(originalPath(asset), asset.getMimeType(), asset.getOriginalFileName());
    }

    private Path originalPath(final Asset asset) {
        return asset.getSource() == AssetSource.EXTERNAL
                ? libraryPaths.resolve(asset.getLibraryId(), asset.getOriginalPath())
                : storage.resolve(asset.getOriginalPath());
    }

    // Derivatives live under the owner's directory, whoever is asking, and show the effective (edited) content.

    @Transactional(readOnly = true)
    public StoredFile thumbnail(final UUID viewer, final UUID assetId) {
        final Asset asset = requireThumbnail(viewer, assetId);
        return StoredFile.versioned(storage.thumbnailPath(asset.getOwnerId(), asset.getId()), "image/jpeg", asset.getId() + "-thumb.jpg", asset);
    }

    /** The TV-sized cast JPEG of a photo, rendered once and kept with the other derivatives; 404 when none can be made. */
    public StoredFile tvImage(final UUID viewer, final UUID assetId) throws IOException {
        final Asset asset = get(viewer, assetId);
        if (asset.getMediaKind() != MediaKind.PHOTO) {
            throw new NotFoundException("Not a photo");
        }
        final Path target = storage.tvPath(asset.getOwnerId(), asset.getId());
        if (!Files.isReadable(target) && !derivatives.renderTv(editFiles.effectiveSource(asset), target)) {
            throw new NotFoundException("No TV image for this format");
        }
        return StoredFile.versioned(target, "image/jpeg", asset.getId() + "-tv.jpg", asset);
    }

    @Transactional(readOnly = true)
    public StoredFile preview(final UUID viewer, final UUID assetId) {
        final Asset asset = requireThumbnail(viewer, assetId);
        return StoredFile.versioned(storage.previewPath(asset.getOwnerId(), asset.getId()), "image/jpeg", asset.getId() + "-preview.jpg", asset);
    }

    private Asset requireThumbnail(final UUID viewer, final UUID assetId) {
        final Asset asset = get(viewer, assetId);
        if (!asset.hasThumbnail()) {
            throw new NotFoundException("No derivative available for this asset");
        }
        return asset;
    }

    // ---------------------------------------------------------------- lifecycle

    @Transactional
    public List<AssetDto> trash(final UUID ownerId, final Collection<UUID> ids) {
        final Instant now = Timestamps.now(clock);
        final List<Asset> assets = repository.findAllByIdInAndOwnerId(ids, ownerId);
        // Read-only library assets too: the trash only hides them, their files are never touched.
        assets.stream().filter(a -> a.getStatus() == AssetStatus.ACTIVE).forEach(a -> a.trash(now));
        return assets.stream().map(AssetDto::from).toList();
    }

    @Transactional
    public List<AssetDto> restore(final UUID ownerId, final Collection<UUID> ids) {
        final Instant now = Timestamps.now(clock);
        final List<Asset> assets = repository.findAllByIdInAndOwnerId(ids, ownerId);
        assets.stream().filter(a -> a.getStatus() == AssetStatus.TRASHED).forEach(a -> a.restore(now));
        return assets.stream().map(AssetDto::from).toList();
    }

    /** Permanently deletes trashed assets; active assets must be trashed first. External assets stay in the trash. */
    public int purge(final UUID ownerId, final Collection<UUID> ids) {
        final List<Asset> candidates = transactions.execute(status -> repository.findAllByIdInAndOwnerId(ids, ownerId));
        return purgeTrashed(candidates);
    }

    public int emptyTrash(final UUID ownerId) {
        final List<Asset> candidates = transactions.execute(status -> repository.findAllByOwnerIdAndStatus(ownerId, AssetStatus.TRASHED));
        return purgeTrashed(candidates);
    }

    public int purgeExpired() {
        final Instant before = Timestamps.now(clock).minus(properties.trash().retention());
        int total = 0;
        while (true) {
            final List<Asset> batch = transactions.execute(status -> repository.expiredTrash(before, Pageable.ofSize(PURGE_BATCH)));
            if (batch == null || batch.isEmpty()) {
                return total;
            }
            total += purgeTrashed(batch);
        }
    }

    private record Removal(UUID ownerId, UUID assetId, Path original) {
    }

    private int purgeTrashed(final List<Asset> candidates) {
        final List<UUID> ids = candidates.stream()
                .filter(a -> a.getStatus() == AssetStatus.TRASHED)
                .map(Asset::getId)
                .toList();
        if (ids.isEmpty()) {
            return 0;
        }
        final Instant now = Timestamps.now(clock);
        final List<Removal> removals = transactions.execute(status -> {
            final List<Removal> result = new ArrayList<>();
            for (final Asset asset : repository.findAllById(ids)) {
                if (asset.getStatus() != AssetStatus.TRASHED || !asset.isDeletable()) {
                    continue;
                }
                final Path original = asset.getOriginalPath() == null ? null : storage.resolve(asset.getOriginalPath());
                asset.markDeleted(now);
                result.add(new Removal(asset.getOwnerId(), asset.getId(), original));
            }
            return result;
        });
        for (final Removal removal : removals) {
            deleteFiles(removal.ownerId(), removal.assetId(), removal.original());
            editFiles.discard(removal.ownerId(), removal.assetId());
        }
        return removals.size();
    }

    private void deleteFiles(final UUID ownerId, final UUID assetId, final Path original) {
        derivatives.delete(ownerId, assetId);
        if (original == null) {
            return;
        }
        try {
            Files.deleteIfExists(original);
        } catch (final IOException e) {
            log.warn("Could not delete original {} of asset {}: {}", original, assetId, e.getMessage());
        }
    }
}
