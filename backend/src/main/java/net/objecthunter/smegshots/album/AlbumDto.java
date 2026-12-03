package net.objecthunter.smegshots.album;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * {@code coverAssetId} is the chosen cover or, failing that, the newest active member; null for empty albums.
 * {@code shared} albums belong to a partner and are read-only; {@code ownerName} is only set for them.
 */
public record AlbumDto(
        UUID id,
        String name,
        String description,
        UUID coverAssetId,
        long assetCount,
        boolean hidden,
        Instant createdAt,
        Instant updatedAt,
        UUID ownerId,
        String ownerName,
        boolean shared) {

    /** The owner's own view. */
    public static AlbumDto from(final Album album, final UUID cover, final long assetCount) {
        return forViewer(album, cover, assetCount, album.getOwnerId(), Map.of());
    }

    public static AlbumDto forViewer(
            final Album album, final UUID cover, final long assetCount, final UUID viewer, final Map<UUID, String> ownerNames) {
        final boolean shared = !album.getOwnerId().equals(viewer);
        return AlbumDto.builder()
                .id(album.getId())
                .name(album.getName())
                .description(album.getDescription())
                .coverAssetId(cover)
                .assetCount(assetCount)
                .hidden(album.isHidden())
                .createdAt(album.getCreatedAt())
                .updatedAt(album.getUpdatedAt())
                .ownerId(album.getOwnerId())
                .ownerName(shared ? ownerNames.get(album.getOwnerId()) : null)
                .shared(shared)
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UUID id;
        private String name;
        private String description;
        private UUID coverAssetId;
        private long assetCount;
        private boolean hidden;
        private Instant createdAt;
        private Instant updatedAt;
        private UUID ownerId;
        private String ownerName;
        private boolean shared;

        private Builder() {
        }

        public Builder id(final UUID value) {
            this.id = value;
            return this;
        }

        public Builder name(final String value) {
            this.name = value;
            return this;
        }

        public Builder description(final String value) {
            this.description = value;
            return this;
        }

        public Builder coverAssetId(final UUID value) {
            this.coverAssetId = value;
            return this;
        }

        public Builder assetCount(final long value) {
            this.assetCount = value;
            return this;
        }

        public Builder hidden(final boolean value) {
            this.hidden = value;
            return this;
        }

        public Builder createdAt(final Instant value) {
            this.createdAt = value;
            return this;
        }

        public Builder updatedAt(final Instant value) {
            this.updatedAt = value;
            return this;
        }

        public Builder ownerId(final UUID value) {
            this.ownerId = value;
            return this;
        }

        public Builder ownerName(final String value) {
            this.ownerName = value;
            return this;
        }

        public Builder shared(final boolean value) {
            this.shared = value;
            return this;
        }

        public AlbumDto build() {
            return new AlbumDto(id, name, description, coverAssetId, assetCount, hidden, createdAt, updatedAt, ownerId,
                    ownerName, shared);
        }
    }
}
