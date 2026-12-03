package net.objecthunter.smegshots.album;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Membership of an asset in an album. */
@Entity
@Table(name = "album_assets")
public class AlbumAsset {

    @EmbeddedId
    private Key key;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt;

    protected AlbumAsset() {
    }

    public AlbumAsset(final UUID albumId, final UUID assetId, final Instant addedAt) {
        this.key = new Key(albumId, assetId);
        this.addedAt = addedAt;
    }

    public Key getKey() {
        return key;
    }

    public Instant getAddedAt() {
        return addedAt;
    }

    @Embeddable
    public static class Key implements Serializable {

        @Column(name = "album_id", nullable = false)
        private UUID albumId;

        @Column(name = "asset_id", nullable = false)
        private UUID assetId;

        protected Key() {
        }

        public Key(final UUID albumId, final UUID assetId) {
            this.albumId = albumId;
            this.assetId = assetId;
        }

        public UUID getAlbumId() {
            return albumId;
        }

        public UUID getAssetId() {
            return assetId;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof Key that && albumId.equals(that.albumId) && assetId.equals(that.assetId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(albumId, assetId);
        }
    }
}
