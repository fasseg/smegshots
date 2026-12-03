package net.objecthunter.smegshots.library;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ExternalLibraryRepository extends JpaRepository<ExternalLibrary, UUID> {

    List<ExternalLibrary> findAllByOrderByNameAsc();

    List<ExternalLibrary> findAllByOwnerIdOrderByNameAsc(UUID ownerId);
}
