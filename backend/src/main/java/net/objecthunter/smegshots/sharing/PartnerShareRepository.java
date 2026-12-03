package net.objecthunter.smegshots.sharing;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PartnerShareRepository extends JpaRepository<PartnerShare, PartnerShare.Key> {

    List<PartnerShare> findAllByKeyOwnerId(UUID ownerId);

    List<PartnerShare> findAllByKeyPartnerId(UUID partnerId);

    boolean existsByKeyOwnerIdAndKeyPartnerId(UUID ownerId, UUID partnerId);

    /** Owners whose library the partner chose to see in their own timeline. */
    @Query("select s.key.ownerId from PartnerShare s where s.key.partnerId = :partnerId and s.showInTimeline = true")
    List<UUID> ownersMergedFor(@Param("partnerId") UUID partnerId);
}
