package net.objecthunter.smegshots.library;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ScanIssueRepository extends JpaRepository<ScanIssue, Long> {

    List<ScanIssue> findAllByLibraryIdOrderByKindAscPathAsc(UUID libraryId);

    long countByLibraryIdAndKind(UUID libraryId, ScanIssue.Kind kind);

    @Modifying
    @Query("delete from ScanIssue i where i.libraryId = :libraryId")
    void deleteAllByLibraryId(@Param("libraryId") UUID libraryId);
}
