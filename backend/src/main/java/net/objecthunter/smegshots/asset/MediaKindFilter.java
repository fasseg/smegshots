package net.objecthunter.smegshots.asset;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import net.objecthunter.smegshots.error.BadRequestException;
import net.objecthunter.smegshots.media.MediaKind;

/** Media kind filter from the `kind` query parameter: "photo", "video" or "all" (case-insensitive). */
public enum MediaKindFilter {
    ALL(Set.of(MediaKind.PHOTO, MediaKind.VIDEO)),
    PHOTO(Set.of(MediaKind.PHOTO)),
    VIDEO(Set.of(MediaKind.VIDEO));

    private final Set<MediaKind> kinds;
    private final Set<String> kindNames;

    MediaKindFilter(final Set<MediaKind> kinds) {
        this.kinds = kinds;
        this.kindNames = kinds.stream().map(MediaKind::name).collect(Collectors.toUnmodifiableSet());
    }

    public static MediaKindFilter parse(final String value) {
        if (value == null || value.isBlank()) {
            return ALL;
        }
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "all" -> ALL;
            case "photo" -> PHOTO;
            case "video" -> VIDEO;
            default -> throw new BadRequestException("kind must be photo, video or all");
        };
    }

    /** Matching kinds for JPQL queries. */
    public Set<MediaKind> kinds() {
        return kinds;
    }

    /** Matching kinds as stored in the {@code media_kind} column, for native queries. */
    public Set<String> kindNames() {
        return kindNames;
    }
}
