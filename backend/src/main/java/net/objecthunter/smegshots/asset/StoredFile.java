package net.objecthunter.smegshots.asset;

import java.nio.file.Path;

/** A file to stream; {@code etag} is set for content that changes with the asset's content version, null otherwise. */
public record StoredFile(Path path, String mimeType, String fileName, String etag) {

    /** Content that never changes for the asset (originals, editing sources). */
    public static StoredFile immutable(final Path path, final String mimeType, final String fileName) {
        return new StoredFile(path, mimeType, fileName, null);
    }

    /** Effective content (derivatives, edited image), tagged {@code "<id>-<contentVersion>"}. */
    public static StoredFile versioned(final Path path, final String mimeType, final String fileName, final Asset asset) {
        return new StoredFile(path, mimeType, fileName, "\"" + asset.getId() + "-" + asset.getContentVersion() + "\"");
    }
}
