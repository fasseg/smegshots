package net.objecthunter.smegshots.user;

import java.util.UUID;

import net.objecthunter.smegshots.library.ExternalLibrary;

/** One of the caller's read-only libraries, as a choice for the origin filter. */
public record MyLibraryDto(UUID id, String name, int fileCount) {

    public static MyLibraryDto from(final ExternalLibrary library) {
        return new MyLibraryDto(library.getId(), library.getName(), library.getFileCount());
    }
}
