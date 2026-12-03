package net.objecthunter.smegshots.asset;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import net.objecthunter.smegshots.sharing.SharedVisibility;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AssetRepository extends JpaRepository<Asset, UUID> {

    /** Counts and byte sums per kind, source and status for everything that is not a tombstone. */
    record Aggregate(net.objecthunter.smegshots.media.MediaKind mediaKind, AssetSource source, AssetStatus status, boolean hidden, long count, long bytes) {
    }

    @Query("""
            select new net.objecthunter.smegshots.asset.AssetRepository$Aggregate(a.mediaKind, a.source, a.status, a.hidden, count(a), coalesce(sum(a.sizeBytes), 0L))
            from Asset a
            where a.ownerId = :ownerId and a.status <> net.objecthunter.smegshots.asset.AssetStatus.DELETED
            group by a.mediaKind, a.source, a.status, a.hidden""")
    List<Aggregate> aggregateByOwner(@Param("ownerId") UUID ownerId);

    Optional<Asset> findByOwnerIdAndChecksum(UUID ownerId, String checksum);

    List<Asset> findAllByOwnerIdAndChecksumIn(UUID ownerId, Collection<String> checksums);

    Optional<Asset> findByIdAndOwnerId(UUID id, UUID ownerId);

    List<Asset> findAllByIdInAndOwnerId(Collection<UUID> ids, UUID ownerId);

    List<Asset> findAllByOwnerIdAndStatus(UUID ownerId, AssetStatus status);

    List<Asset> findAllByLibraryIdAndStatusNot(UUID libraryId, AssetStatus status);

    List<Asset> findAllByHasThumbnailFalseAndStatusNot(AssetStatus status);

    @Query("""
            select a.id from Asset a
            where a.libraryId = :libraryId and a.status = net.objecthunter.smegshots.asset.AssetStatus.ACTIVE
            order by a.id""")
    List<UUID> activeIdsInLibrary(@Param("libraryId") UUID libraryId);

    @Query("""
            select a.id from Asset a
            where a.source = net.objecthunter.smegshots.asset.AssetSource.UPLOAD and a.status = net.objecthunter.smegshots.asset.AssetStatus.ACTIVE
            order by a.id""")
    List<UUID> activeUploadIds();

    /** Videos whose file may hold a position that was never read; trashed ones too, since they can come back. */
    @Query("""
            select a.id from Asset a
            where a.mediaKind = net.objecthunter.smegshots.media.MediaKind.VIDEO and a.latitude is null
              and a.status <> net.objecthunter.smegshots.asset.AssetStatus.DELETED and a.originalPath is not null
            order by a.id""")
    List<UUID> videoIdsWithoutLocation();

    /**
     * Own rows filtered by the hidden flags, other owners' rows by {@link SharedVisibility}. The origin filter keeps
     * uploads of every owner, or one library of the viewer.
     */
    String TIMELINE_SCOPE = "a.ownerId in :owners and a.status = :status"
            + " and a.rating >= :minRating and (:unratedOnly = false or a.rating = 0) and a.mediaKind in :kinds"
            + " and (:uploadsOnly = false or a.source = net.objecthunter.smegshots.asset.AssetSource.UPLOAD)"
            + " and (:libraryOnly = false or (a.ownerId = :viewer and a.libraryId = :libraryId))"
            + " and ((a.ownerId = :viewer and (a.hidden = :hidden or :all = true))"
            + " or (a.ownerId <> :viewer and (" + SharedVisibility.JPQL + ")))";

    @Query("select a from Asset a where " + TIMELINE_SCOPE + """

            order by a.takenAt desc, a.id desc""")
    List<Asset> timelineFirstPage(
            @Param("viewer") UUID viewer,
            @Param("owners") Collection<UUID> owners,
            @Param("status") AssetStatus status,
            @Param("hidden") boolean hidden,
            @Param("all") boolean all,
            @Param("minRating") int minRating,
            @Param("unratedOnly") boolean unratedOnly,
            @Param("kinds") Collection<net.objecthunter.smegshots.media.MediaKind> kinds,
            @Param("uploadsOnly") boolean uploadsOnly,
            @Param("libraryOnly") boolean libraryOnly,
            @Param("libraryId") UUID libraryId,
            Pageable pageable);

    @Query("select a from Asset a where " + TIMELINE_SCOPE + """

              and (a.takenAt < :takenAt or (a.takenAt = :takenAt and a.id < :id))
            order by a.takenAt desc, a.id desc""")
    List<Asset> timelinePageAfter(
            @Param("viewer") UUID viewer,
            @Param("owners") Collection<UUID> owners,
            @Param("status") AssetStatus status,
            @Param("hidden") boolean hidden,
            @Param("all") boolean all,
            @Param("minRating") int minRating,
            @Param("unratedOnly") boolean unratedOnly,
            @Param("kinds") Collection<net.objecthunter.smegshots.media.MediaKind> kinds,
            @Param("uploadsOnly") boolean uploadsOnly,
            @Param("libraryOnly") boolean libraryOnly,
            @Param("libraryId") UUID libraryId,
            @Param("takenAt") Instant takenAt,
            @Param("id") UUID id,
            Pageable pageable);

    /** Newer than the cursor, oldest first; the service reverses it into timeline order. */
    @Query("select a from Asset a where " + TIMELINE_SCOPE + """

              and (a.takenAt > :takenAt or (a.takenAt = :takenAt and a.id > :id))
            order by a.takenAt asc, a.id asc""")
    List<Asset> timelineNewer(
            @Param("viewer") UUID viewer,
            @Param("owners") Collection<UUID> owners,
            @Param("status") AssetStatus status,
            @Param("hidden") boolean hidden,
            @Param("all") boolean all,
            @Param("minRating") int minRating,
            @Param("unratedOnly") boolean unratedOnly,
            @Param("kinds") Collection<net.objecthunter.smegshots.media.MediaKind> kinds,
            @Param("uploadsOnly") boolean uploadsOnly,
            @Param("libraryOnly") boolean libraryOnly,
            @Param("libraryId") UUID libraryId,
            @Param("takenAt") Instant takenAt,
            @Param("id") UUID id,
            Pageable pageable);

    /** Newest asset whose local capture time is before {@code localEnd}: where a jump to a day starts. */
    @Query("select a from Asset a where " + TIMELINE_SCOPE + """

              and a.takenAtLocal < :localEnd
            order by a.takenAt desc, a.id desc""")
    List<Asset> timelineAnchor(
            @Param("viewer") UUID viewer,
            @Param("owners") Collection<UUID> owners,
            @Param("status") AssetStatus status,
            @Param("hidden") boolean hidden,
            @Param("all") boolean all,
            @Param("minRating") int minRating,
            @Param("unratedOnly") boolean unratedOnly,
            @Param("kinds") Collection<net.objecthunter.smegshots.media.MediaKind> kinds,
            @Param("uploadsOnly") boolean uploadsOnly,
            @Param("libraryOnly") boolean libraryOnly,
            @Param("libraryId") UUID libraryId,
            @Param("localEnd") java.time.LocalDateTime localEnd,
            Pageable pageable);

    /** Days (by local capture date) that have assets, newest first, with counts. */
    @Query(value = "select cast(a.taken_at_local as date) as day, count(*) as count from assets a"
            + " where a.owner_id in (:owners) and a.status = 'ACTIVE'"
            + " and a.rating >= :minRating and (:unratedOnly = false or a.rating = 0) and a.media_kind in (:kinds)"
            + " and (:uploadsOnly = false or a.source = 'UPLOAD')"
            + " and (:libraryOnly = false or (a.owner_id = :viewer and a.library_id = :libraryId))"
            + " and ((a.owner_id = :viewer and (a.hidden = :hidden or :all = true))"
            + " or (a.owner_id <> :viewer and (" + SharedVisibility.SQL + ")))"
            + " group by 1 order by 1 desc", nativeQuery = true)
    List<Object[]> timelineDays(
            @Param("viewer") UUID viewer,
            @Param("owners") Collection<UUID> owners,
            @Param("hidden") boolean hidden,
            @Param("all") boolean all,
            @Param("minRating") int minRating,
            @Param("unratedOnly") boolean unratedOnly,
            @Param("kinds") Collection<String> kinds,
            @Param("uploadsOnly") boolean uploadsOnly,
            @Param("libraryOnly") boolean libraryOnly,
            @Param("libraryId") UUID libraryId);

    /**
     * The map's grid: the world cut into cells of {@code cellLon} x {@code cellLat} degrees from -180/-90, one row per
     * cell that has items in the box. Same scope as the timeline without its filters. Columns: cell x, cell y, count,
     * average latitude and longitude, west, south, east, north of the members, then id and content version of the
     * newest member with a thumbnail (null when none has one).
     */
    @Query(value = "select floor((a.longitude + 180) / :cellLon) as cx, floor((a.latitude + 90) / :cellLat) as cy,"
            + " count(*) as members, avg(a.latitude), avg(a.longitude),"
            + " min(a.longitude), min(a.latitude), max(a.longitude), max(a.latitude),"
            + " (array_agg(a.id order by a.taken_at desc, a.id desc) filter (where a.has_thumbnail))[1],"
            + " (array_agg(a.content_version order by a.taken_at desc, a.id desc) filter (where a.has_thumbnail))[1]"
            + " from assets a"
            + " where a.owner_id in (:owners) and a.status = 'ACTIVE' and a.latitude is not null and a.longitude is not null"
            + " and ((a.owner_id = :viewer and (a.hidden = false or :all = true))"
            + " or (a.owner_id <> :viewer and (" + SharedVisibility.SQL + ")))"
            + " and a.latitude >= :south and a.latitude <= :north"
            + " and ((:wraps = false and a.longitude >= :west and a.longitude <= :east)"
            + " or (:wraps = true and (a.longitude >= :west or a.longitude <= :east)))"
            + " group by 1, 2 order by 3 desc, 1, 2 limit :limit", nativeQuery = true)
    List<Object[]> mapClusters(
            @Param("viewer") UUID viewer,
            @Param("owners") Collection<UUID> owners,
            @Param("all") boolean all,
            @Param("cellLon") double cellLon,
            @Param("cellLat") double cellLat,
            @Param("west") double west,
            @Param("south") double south,
            @Param("east") double east,
            @Param("north") double north,
            @Param("wraps") boolean wraps,
            @Param("limit") int limit);

    /** Items with a position inside a box, edges included; {@code wraps} when the box crosses the antimeridian. */
    String MAP_BOX = " and a.latitude is not null and a.longitude is not null"
            + " and a.latitude >= :south and a.latitude <= :north"
            + " and ((:wraps = false and a.longitude >= :west and a.longitude <= :east)"
            + " or (:wraps = true and (a.longitude >= :west or a.longitude <= :east)))";

    @Query("select a from Asset a where " + TIMELINE_SCOPE + MAP_BOX + """

            order by a.takenAt desc, a.id desc""")
    List<Asset> placeFirstPage(
            @Param("viewer") UUID viewer,
            @Param("owners") Collection<UUID> owners,
            @Param("status") AssetStatus status,
            @Param("hidden") boolean hidden,
            @Param("all") boolean all,
            @Param("minRating") int minRating,
            @Param("unratedOnly") boolean unratedOnly,
            @Param("kinds") Collection<net.objecthunter.smegshots.media.MediaKind> kinds,
            @Param("uploadsOnly") boolean uploadsOnly,
            @Param("libraryOnly") boolean libraryOnly,
            @Param("libraryId") UUID libraryId,
            @Param("west") double west,
            @Param("south") double south,
            @Param("east") double east,
            @Param("north") double north,
            @Param("wraps") boolean wraps,
            Pageable pageable);

    @Query("select a from Asset a where " + TIMELINE_SCOPE + MAP_BOX + """

              and (a.takenAt < :takenAt or (a.takenAt = :takenAt and a.id < :id))
            order by a.takenAt desc, a.id desc""")
    List<Asset> placePageAfter(
            @Param("viewer") UUID viewer,
            @Param("owners") Collection<UUID> owners,
            @Param("status") AssetStatus status,
            @Param("hidden") boolean hidden,
            @Param("all") boolean all,
            @Param("minRating") int minRating,
            @Param("unratedOnly") boolean unratedOnly,
            @Param("kinds") Collection<net.objecthunter.smegshots.media.MediaKind> kinds,
            @Param("uploadsOnly") boolean uploadsOnly,
            @Param("libraryOnly") boolean libraryOnly,
            @Param("libraryId") UUID libraryId,
            @Param("west") double west,
            @Param("south") double south,
            @Param("east") double east,
            @Param("north") double north,
            @Param("wraps") boolean wraps,
            @Param("takenAt") Instant takenAt,
            @Param("id") UUID id,
            Pageable pageable);

    @Query("""
            select count(m) > 0 from AlbumAsset m, Album al
            where m.key.albumId = al.id and m.key.assetId = :assetId and al.hidden = true""")
    boolean inHiddenAlbum(@Param("assetId") UUID assetId);

    /** Bumps {@code updatedAt} so change feeds carry a visibility change that did not touch the row itself. */
    @Modifying(flushAutomatically = true)
    @Query("update Asset a set a.updatedAt = :now where a.id in :ids")
    int touch(@Param("ids") Collection<UUID> ids, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Asset a set a.updatedAt = :now
            where a.id in (select m.key.assetId from AlbumAsset m where m.key.albumId = :albumId)""")
    int touchAlbumMembers(@Param("albumId") UUID albumId, @Param("now") Instant now);

    /** A row of the partner feed and whether the partner may see it. */
    record PartnerChange(Asset asset, boolean visible) {
    }

    @Query("select new net.objecthunter.smegshots.asset.AssetRepository$PartnerChange(a, case when (" + SharedVisibility.JPQL + ")"
            + " then true else false end) from Asset a where a.ownerId = :ownerId"
            + " and (a.updatedAt > :updatedAt or (a.updatedAt = :updatedAt and a.id > :id))"
            + " order by a.updatedAt asc, a.id asc")
    List<PartnerChange> partnerChangesAfter(
            @Param("ownerId") UUID ownerId,
            @Param("updatedAt") Instant updatedAt,
            @Param("id") UUID id,
            Pageable pageable);

    @Query("""
            select a from Asset a
            where a.ownerId = :ownerId and a.status = net.objecthunter.smegshots.asset.AssetStatus.TRASHED
              and (a.hidden = false or :includeHidden = true)
            order by a.trashedAt desc, a.id desc""")
    List<Asset> trashFirstPage(@Param("ownerId") UUID ownerId, @Param("includeHidden") boolean includeHidden, Pageable pageable);

    @Query("""
            select a from Asset a
            where a.ownerId = :ownerId and a.status = net.objecthunter.smegshots.asset.AssetStatus.TRASHED
              and (a.hidden = false or :includeHidden = true)
              and (a.trashedAt < :trashedAt or (a.trashedAt = :trashedAt and a.id < :id))
            order by a.trashedAt desc, a.id desc""")
    List<Asset> trashPageAfter(
            @Param("ownerId") UUID ownerId,
            @Param("includeHidden") boolean includeHidden,
            @Param("trashedAt") Instant trashedAt,
            @Param("id") UUID id,
            Pageable pageable);

    @Query("""
            select a from Asset a
            where a.ownerId = :ownerId
              and (a.updatedAt > :updatedAt or (a.updatedAt = :updatedAt and a.id > :id))
            order by a.updatedAt asc, a.id asc""")
    List<Asset> changesAfter(
            @Param("ownerId") UUID ownerId,
            @Param("updatedAt") Instant updatedAt,
            @Param("id") UUID id,
            Pageable pageable);

    @Query("""
            select a from Asset a
            where a.status = net.objecthunter.smegshots.asset.AssetStatus.TRASHED and a.trashedAt < :before
              and a.source = net.objecthunter.smegshots.asset.AssetSource.UPLOAD
            order by a.trashedAt asc""")
    List<Asset> expiredTrash(@Param("before") Instant before, Pageable pageable);
}
