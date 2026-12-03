package net.objecthunter.smegshots.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ApiTokenRepository extends JpaRepository<ApiToken, UUID> {

    Optional<ApiToken> findByTokenHash(String tokenHash);

    @Modifying
    @Query("delete from ApiToken t where t.userId = :userId")
    void deleteAllByUserId(@Param("userId") UUID userId);

    /** Signs the user out everywhere except on the device that holds {@code keep}. */
    @Modifying
    @Query("delete from ApiToken t where t.userId = :userId and t.id <> :keep")
    void deleteAllByUserIdExcept(@Param("userId") UUID userId, @Param("keep") UUID keep);

    /** Tokens last used (or, never used, created) before {@code before}. */
    @Modifying
    @Query("delete from ApiToken t where coalesce(t.lastUsedAt, t.createdAt) < :before")
    int deleteUnusedSince(@Param("before") Instant before);
}
