package net.objecthunter.smegshots.asset;

import java.util.UUID;

import net.objecthunter.smegshots.error.BadRequestException;

/**
 * Origin filter from the `origin` query parameter: "default" = uploads (the read-write store), a library id = that
 * read-only library of the caller. {@code libraryId} is never null so queries bind a typed value.
 */
public record OriginFilter(boolean uploadsOnly, boolean libraryOnly, UUID libraryId) {

    private static final UUID NO_LIBRARY = new UUID(0L, 0L);

    public static final OriginFilter ANY = new OriginFilter(false, false, NO_LIBRARY);

    public static OriginFilter parse(final String value) {
        if (value == null || value.isBlank() || "all".equalsIgnoreCase(value.strip())) {
            return ANY;
        }
        if ("default".equalsIgnoreCase(value.strip())) {
            return new OriginFilter(true, false, NO_LIBRARY);
        }
        try {
            return new OriginFilter(false, true, UUID.fromString(value.strip()));
        } catch (final IllegalArgumentException e) {
            throw new BadRequestException("origin must be all, default or a library id");
        }
    }
}
