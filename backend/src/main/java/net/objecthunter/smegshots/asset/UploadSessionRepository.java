package net.objecthunter.smegshots.asset;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UploadSessionRepository extends JpaRepository<UploadSession, UUID> {

    Optional<UploadSession> findByIdAndOwnerId(UUID id, UUID ownerId);

    Optional<UploadSession> findByOwnerIdAndChecksum(UUID ownerId, String checksum);

    List<UploadSession> findAllByUpdatedAtLessThanEqual(Instant cutoff);
}
