package net.objecthunter.smegshots.edit;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AssetEditRepository extends JpaRepository<AssetEdit, UUID> {

    /** Bytes of saved edits of an owner's assets; they live under the storage root whatever the asset's source. */
    @Query("""
            select coalesce(sum(e.sizeBytes), 0L) from AssetEdit e, Asset a
            where a.id = e.assetId and a.ownerId = :ownerId""")
    long totalBytesByOwner(@Param("ownerId") UUID ownerId);
}
