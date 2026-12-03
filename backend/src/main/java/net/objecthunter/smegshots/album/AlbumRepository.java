package net.objecthunter.smegshots.album;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlbumRepository extends JpaRepository<Album, UUID> {

    List<Album> findAllByOwnerIdAndHiddenOrderByNameAsc(UUID ownerId, boolean hidden);

    List<Album> findAllByOwnerIdOrderByNameAsc(UUID ownerId);

    Optional<Album> findByIdAndOwnerId(UUID id, UUID ownerId);

    @Query("""
            select al from Album al
            where al.ownerId = :ownerId
              and exists (select 1 from AlbumAsset m where m.key.albumId = al.id and m.key.assetId = :assetId)
            order by al.name asc""")
    List<Album> findAllContaining(@Param("ownerId") UUID ownerId, @Param("assetId") UUID assetId);
}
