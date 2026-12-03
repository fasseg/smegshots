package net.objecthunter.smegshots.album;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import net.objecthunter.smegshots.asset.Asset;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlbumAssetRepository extends JpaRepository<AlbumAsset, AlbumAsset.Key> {

    record Count(UUID albumId, long count) {
    }

    // partnerView: a partner looks at the album, so members of any hidden album are left out as well.

    /** Active members per album; trashed and deleted assets do not count. */
    @Query("""
            select new net.objecthunter.smegshots.album.AlbumAssetRepository$Count(m.key.albumId, count(a))
            from AlbumAsset m join Asset a on a.id = m.key.assetId
            where m.key.albumId in :albumIds and a.status = net.objecthunter.smegshots.asset.AssetStatus.ACTIVE
              and (a.hidden = false or :includeHidden = true)
              and (:partnerView = false or not exists (select 1 from AlbumAsset hm, Album hal
                   where hm.key.albumId = hal.id and hm.key.assetId = a.id and hal.hidden = true))
            group by m.key.albumId""")
    List<Count> countActive(
            @Param("albumIds") Collection<UUID> albumIds,
            @Param("includeHidden") boolean includeHidden,
            @Param("partnerView") boolean partnerView);

    /** Ids of all active members in album order (newest first), filtered like the pages. */
    @Query("""
            select a.id from AlbumAsset m join Asset a on a.id = m.key.assetId
            where m.key.albumId = :albumId and a.status = net.objecthunter.smegshots.asset.AssetStatus.ACTIVE
              and (a.hidden = false or :includeHidden = true)
              and (:partnerView = false or not exists (select 1 from AlbumAsset hm, Album hal
                   where hm.key.albumId = hal.id and hm.key.assetId = a.id and hal.hidden = true))
              and a.rating >= :minRating and (:unratedOnly = false or a.rating = 0)
              and a.mediaKind in :kinds
            order by a.takenAt desc, a.id desc""")
    List<UUID> memberIds(
            @Param("albumId") UUID albumId,
            @Param("includeHidden") boolean includeHidden,
            @Param("partnerView") boolean partnerView,
            @Param("minRating") int minRating,
            @Param("unratedOnly") boolean unratedOnly,
            @Param("kinds") Collection<net.objecthunter.smegshots.media.MediaKind> kinds);

    @Query("select m.key.assetId from AlbumAsset m where m.key.albumId = :albumId and m.key.assetId in :assetIds")
    Set<UUID> existingMembers(@Param("albumId") UUID albumId, @Param("assetIds") Collection<UUID> assetIds);

    @Modifying
    @Query("delete from AlbumAsset m where m.key.albumId = :albumId and m.key.assetId in :assetIds")
    int removeMembers(@Param("albumId") UUID albumId, @Param("assetIds") Collection<UUID> assetIds);

    @Query("""
            select a from AlbumAsset m join Asset a on a.id = m.key.assetId
            where m.key.albumId = :albumId and a.status = net.objecthunter.smegshots.asset.AssetStatus.ACTIVE
              and (a.hidden = false or :includeHidden = true)
              and (:partnerView = false or not exists (select 1 from AlbumAsset hm, Album hal
                   where hm.key.albumId = hal.id and hm.key.assetId = a.id and hal.hidden = true))
              and a.rating >= :minRating and (:unratedOnly = false or a.rating = 0)
              and a.mediaKind in :kinds
            order by a.takenAt desc, a.id desc""")
    List<Asset> firstPage(
            @Param("albumId") UUID albumId,
            @Param("includeHidden") boolean includeHidden,
            @Param("partnerView") boolean partnerView,
            @Param("minRating") int minRating,
            @Param("unratedOnly") boolean unratedOnly,
            @Param("kinds") Collection<net.objecthunter.smegshots.media.MediaKind> kinds,
            Pageable pageable);

    @Query("""
            select a from AlbumAsset m join Asset a on a.id = m.key.assetId
            where m.key.albumId = :albumId and a.status = net.objecthunter.smegshots.asset.AssetStatus.ACTIVE
              and (a.hidden = false or :includeHidden = true)
              and (:partnerView = false or not exists (select 1 from AlbumAsset hm, Album hal
                   where hm.key.albumId = hal.id and hm.key.assetId = a.id and hal.hidden = true))
              and a.rating >= :minRating and (:unratedOnly = false or a.rating = 0)
              and a.mediaKind in :kinds
              and (a.takenAt < :takenAt or (a.takenAt = :takenAt and a.id < :id))
            order by a.takenAt desc, a.id desc""")
    List<Asset> pageAfter(
            @Param("albumId") UUID albumId,
            @Param("includeHidden") boolean includeHidden,
            @Param("partnerView") boolean partnerView,
            @Param("minRating") int minRating,
            @Param("unratedOnly") boolean unratedOnly,
            @Param("kinds") Collection<net.objecthunter.smegshots.media.MediaKind> kinds,
            @Param("takenAt") Instant takenAt,
            @Param("id") UUID id,
            Pageable pageable);
}
