package net.objecthunter.smegshots.album;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import net.objecthunter.smegshots.asset.Asset;
import net.objecthunter.smegshots.asset.AssetDto;
import net.objecthunter.smegshots.asset.AssetRepository;
import net.objecthunter.smegshots.asset.AssetStatus;
import net.objecthunter.smegshots.common.Cursor;
import net.objecthunter.smegshots.common.PageDto;
import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.error.BadRequestException;
import net.objecthunter.smegshots.error.NotFoundException;
import net.objecthunter.smegshots.sharing.AccessPolicy;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AlbumService {

    private final AlbumRepository albums;
    private final AlbumAssetRepository members;
    private final AssetRepository assets;
    private final AccessPolicy accessPolicy;
    private final Clock clock;

    public AlbumService(
            final AlbumRepository albums,
            final AlbumAssetRepository members,
            final AssetRepository assets,
            final AccessPolicy accessPolicy,
            final Clock clock) {
        this.albums = albums;
        this.members = members;
        this.assets = assets;
        this.accessPolicy = accessPolicy;
        this.clock = clock;
    }

    /**
     * Visible albums by default. {@code includeHidden} mixes hidden albums in and counts hidden members everywhere;
     * {@code hidden} (deprecated) lists only hidden albums.
     */
    @Transactional(readOnly = true)
    public List<AlbumDto> list(final UUID ownerId, final boolean hidden, final boolean includeHidden) {
        final List<Album> found = includeHidden && !hidden
                ? albums.findAllByOwnerIdOrderByNameAsc(ownerId)
                : albums.findAllByOwnerIdAndHiddenOrderByNameAsc(ownerId, hidden);
        return describe(found, ownerId, includeHidden);
    }

    /** A partner's non-hidden albums by name; 404 unless shared with the viewer. */
    @Transactional(readOnly = true)
    public List<AlbumDto> listShared(final UUID viewer, final UUID ownerId) {
        accessPolicy.requireShare(ownerId, viewer);
        return describe(albums.findAllByOwnerIdAndHiddenOrderByNameAsc(ownerId, false), viewer, false);
    }

    /** Own album (hidden ones too) or one a partner shares; see {@link AccessPolicy#readableAlbum}. */
    @Transactional(readOnly = true)
    public AlbumDto get(final UUID viewer, final UUID albumId, final boolean includeHidden) {
        return describe(List.of(accessPolicy.readableAlbum(viewer, albumId)), viewer, includeHidden).getFirst();
    }

    /** Hidden albums only with {@code includeHidden}. Owner-only: a partner's asset yields an empty list. */
    @Transactional(readOnly = true)
    public List<AlbumDto> albumsOf(final UUID ownerId, final UUID assetId, final boolean includeHidden) {
        return describe(albums.findAllContaining(ownerId, assetId).stream()
                .filter(album -> includeHidden || !album.isHidden())
                .toList(), ownerId, includeHidden);
    }

    /** Flipping the flag changes what partners see of the members, so their change feed gets bumped too. */
    @Transactional
    public AlbumDto setHidden(final UUID ownerId, final UUID albumId, final boolean hidden) {
        final Album album = require(ownerId, albumId);
        if (album.isHidden() != hidden) {
            final Instant now = Timestamps.now(clock);
            album.hide(hidden, now);
            assets.touchAlbumMembers(albumId, now);
        }
        return describe(List.of(album), ownerId, false).getFirst();
    }

    /** A hidden album can be created in one call. */
    @Transactional
    public AlbumDto create(final UUID ownerId, final AlbumRequest request) {
        final Instant now = Timestamps.now(clock);
        final Album album = Album.builder()
                .id(UUID.randomUUID())
                .ownerId(ownerId)
                .name(request.name().strip())
                .description(blankToNull(request.description()))
                .createdAt(now)
                .build();
        if (request.createHidden()) {
            album.hide(true, now);
        }
        albums.save(album);
        if (request.coverAssetId() != null) {
            setCover(album, request.coverAssetId());
        }
        return AlbumDto.from(album, album.getCoverAssetId(), 0);
    }

    @Transactional
    public AlbumDto update(final UUID ownerId, final UUID albumId, final AlbumRequest request) {
        final Album album = require(ownerId, albumId);
        album.update(request.name().strip(), blankToNull(request.description()), Timestamps.now(clock));
        if (request.coverAssetId() != null) {
            setCover(album, request.coverAssetId());
        }
        return describe(List.of(album), ownerId, false).getFirst();
    }

    @Transactional
    public void delete(final UUID ownerId, final UUID albumId) {
        final Album album = require(ownerId, albumId);
        if (album.isHidden()) {
            assets.touchAlbumMembers(albumId, Timestamps.now(clock));
        }
        albums.delete(album);
    }

    /**
     * Adds the caller's own non-deleted assets; unknown, foreign and tombstoned ids are ignored. Assets added to a hidden
     * album become hidden themselves; removing them later does not unhide them.
     */
    @Transactional
    public AlbumDto addAssets(final UUID ownerId, final UUID albumId, final Collection<UUID> assetIds) {
        final Album album = require(ownerId, albumId);
        final Instant now = Timestamps.now(clock);
        final Set<UUID> present = new HashSet<>(members.existingMembers(albumId, assetIds));
        final List<Asset> owned = assets.findAllByIdInAndOwnerId(assetIds, ownerId);
        if (album.isHidden()) {
            owned.stream()
                    .filter(asset -> asset.getStatus() != AssetStatus.DELETED && !asset.isHidden())
                    .forEach(asset -> asset.hide(true, now));
        }
        final List<AlbumAsset> added = owned.stream()
                .filter(asset -> asset.getStatus() != AssetStatus.DELETED && !present.contains(asset.getId()))
                .map(asset -> new AlbumAsset(albumId, asset.getId(), now))
                .toList();
        if (!added.isEmpty()) {
            members.saveAll(added);
            album.touch(now);
        }
        return describe(List.of(album), ownerId, false).getFirst();
    }

    @Transactional
    public AlbumDto removeAssets(final UUID ownerId, final UUID albumId, final Collection<UUID> assetIds) {
        final Album album = require(ownerId, albumId);
        final Set<UUID> removed = members.existingMembers(albumId, assetIds);
        if (removed.isEmpty()) {
            return describe(List.of(album), ownerId, false).getFirst();
        }
        final Instant now = Timestamps.now(clock);
        members.removeMembers(albumId, removed);
        album.touch(now);
        if (album.getCoverAssetId() != null && removed.contains(album.getCoverAssetId())) {
            album.cover(null, now);
        }
        if (album.isHidden()) {
            // Leaving a hidden album may make them visible to partners again.
            assets.touch(removed, now);
        }
        return describe(List.of(album), ownerId, false).getFirst();
    }

    @Transactional(readOnly = true)
    public PageDto<AssetDto> assets(
            final UUID viewer,
            final UUID albumId,
            final String cursor,
            final int limit,
            final net.objecthunter.smegshots.asset.RatingFilter rating,
            final net.objecthunter.smegshots.asset.MediaKindFilter kind,
            final boolean showHidden) {
        final Album album = accessPolicy.readableAlbum(viewer, albumId);
        final boolean includeHidden = includesHidden(album, viewer, showHidden);
        final boolean partnerView = !album.getOwnerId().equals(viewer);
        final Pageable pageable = Pageable.ofSize(limit + 1);
        final List<Asset> rows;
        if (cursor == null) {
            rows = members.firstPage(albumId, includeHidden, partnerView, rating.minRating(), rating.unratedOnly(),
                    kind.kinds(), pageable);
        } else {
            final Cursor decoded = Cursor.decode(cursor);
            rows = members.pageAfter(albumId, includeHidden, partnerView, rating.minRating(), rating.unratedOnly(), kind.kinds(),
                    decoded.timestamp(), decoded.id(), pageable);
        }
        final boolean hasMore = rows.size() > limit;
        final List<Asset> items = hasMore ? rows.subList(0, limit) : rows;
        final String next = hasMore ? new Cursor(items.getLast().getTakenAt(), items.getLast().getId()).encode() : null;
        final Map<UUID, String> names = partnerView ? accessPolicy.ownerNames(Set.of(album.getOwnerId())) : Map.of();
        return new PageDto<>(items.stream().map(asset -> AssetDto.forViewer(asset, viewer, names)).toList(), next);
    }

    /** All member ids in one response, so slideshows can shuffle the whole album before playing. */
    @Transactional(readOnly = true)
    public List<UUID> assetIds(
            final UUID viewer,
            final UUID albumId,
            final net.objecthunter.smegshots.asset.RatingFilter rating,
            final net.objecthunter.smegshots.asset.MediaKindFilter kind,
            final boolean showHidden) {
        final Album album = accessPolicy.readableAlbum(viewer, albumId);
        final boolean partnerView = !album.getOwnerId().equals(viewer);
        return members.memberIds(albumId, includesHidden(album, viewer, showHidden), partnerView, rating.minRating(), rating.unratedOnly(), kind.kinds());
    }

    private void setCover(final Album album, final UUID assetId) {
        final boolean member = !members.existingMembers(album.getId(), List.of(assetId)).isEmpty();
        if (!member) {
            throw new BadRequestException("Cover must be an asset of the album");
        }
        album.cover(assetId, Timestamps.now(clock));
    }

    private record CountGroup(boolean hidden, boolean partnerView) {
    }

    /** Hidden albums always include hidden members; normal ones only on request and only for the owner. */
    private static boolean includesHidden(final Album album, final UUID viewer, final boolean showHidden) {
        return album.getOwnerId().equals(viewer) && (album.isHidden() || showHidden);
    }

    /** Counts and covers as {@code viewer} sees them: partners only count and see members visible to them. */
    private List<AlbumDto> describe(final List<Album> list, final UUID viewer, final boolean showHidden) {
        if (list.isEmpty()) {
            return List.of();
        }
        final Map<UUID, Long> counts = new HashMap<>();
        list.stream()
                .collect(Collectors.groupingBy(
                        album -> new CountGroup(includesHidden(album, viewer, showHidden), !album.getOwnerId().equals(viewer)),
                        Collectors.mapping(Album::getId, Collectors.toList())))
                .forEach((group, ids) -> members.countActive(ids, group.hidden(), group.partnerView())
                        .forEach(c -> counts.put(c.albumId(), c.count())));
        final Set<UUID> foreign = list.stream()
                .map(Album::getOwnerId)
                .filter(owner -> !owner.equals(viewer))
                .collect(Collectors.toUnmodifiableSet());
        final Map<UUID, String> names = accessPolicy.ownerNames(foreign);
        return list.stream()
                .map(album -> AlbumDto.forViewer(album, cover(album, viewer, showHidden), counts.getOrDefault(album.getId(), 0L), viewer, names))
                .toList();
    }

    /** The chosen cover while the viewer can see it, else the newest member they can see. */
    private UUID cover(final Album album, final UUID viewer, final boolean showHidden) {
        final boolean partnerView = !album.getOwnerId().equals(viewer);
        final boolean includeHidden = includesHidden(album, viewer, showHidden);
        if (album.getCoverAssetId() != null) {
            final boolean usable = assets.findById(album.getCoverAssetId())
                    .map(a -> partnerView ? accessPolicy.visibleToPartners(a) : a.getStatus() == AssetStatus.ACTIVE)
                    .orElse(false);
            if (usable) {
                return album.getCoverAssetId();
            }
        }
        return members.firstPage(album.getId(), includeHidden, partnerView, 0, false,
                        net.objecthunter.smegshots.asset.MediaKindFilter.ALL.kinds(), Pageable.ofSize(1)).stream()
                .map(Asset::getId)
                .findFirst()
                .orElse(null);
    }

    private Album require(final UUID ownerId, final UUID albumId) {
        return albums.findByIdAndOwnerId(albumId, ownerId)
                .orElseThrow(() -> new NotFoundException("Album not found"));
    }

    private static String blankToNull(final String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
