package net.objecthunter.smegshots.library;

import java.nio.file.Path;
import java.util.UUID;

import net.objecthunter.smegshots.error.NotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Resolves an external asset's relative path against its library root, refusing anything that escapes it. */
@Component
public class LibraryPaths {

    private final ExternalLibraryRepository repository;

    public LibraryPaths(final ExternalLibraryRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Path resolve(final UUID libraryId, final String relativePath) {
        final ExternalLibrary library = repository.findById(libraryId)
                .orElseThrow(() -> new NotFoundException("Library no longer exists"));
        return resolve(Path.of(library.getPath()), relativePath);
    }

    @Transactional(readOnly = true)
    public Path root(final UUID libraryId) {
        return repository.findById(libraryId)
                .map(library -> Path.of(library.getPath()))
                .orElseThrow(() -> new NotFoundException("Library no longer exists"));
    }

    public static Path resolve(final Path root, final String relativePath) {
        final Path resolved = root.resolve(relativePath).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("Path escapes library root: " + relativePath);
        }
        return resolved;
    }
}
