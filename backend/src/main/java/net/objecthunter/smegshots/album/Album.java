package net.objecthunter.smegshots.album;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "albums")
public class Album {

    @Id
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(nullable = false)
    private String name;

    private String description;

    @Column(name = "cover_asset_id")
    private UUID coverAssetId;

    @Column(nullable = false)
    private boolean hidden;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Album() {
    }

    private Album(final Builder builder) {
        this.id = builder.id;
        this.ownerId = builder.ownerId;
        this.name = builder.name;
        this.description = builder.description;
        this.createdAt = builder.createdAt;
        this.updatedAt = builder.createdAt;
    }

    public static Builder builder() {
        return new Builder();
    }

    public void update(final String newName, final String newDescription, final Instant now) {
        this.name = newName;
        this.description = newDescription;
        this.updatedAt = now;
    }

    public void cover(final UUID assetId, final Instant now) {
        this.coverAssetId = assetId;
        this.updatedAt = now;
    }

    public void touch(final Instant now) {
        this.updatedAt = now;
    }

    public void hide(final boolean value, final Instant now) {
        this.hidden = value;
        this.updatedAt = now;
    }

    public boolean isHidden() {
        return hidden;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public UUID getCoverAssetId() {
        return coverAssetId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public static final class Builder {
        private UUID id;
        private UUID ownerId;
        private String name;
        private String description;
        private Instant createdAt;

        private Builder() {
        }

        public Builder id(final UUID value) {
            this.id = value;
            return this;
        }

        public Builder ownerId(final UUID value) {
            this.ownerId = value;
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

        public Builder createdAt(final Instant value) {
            this.createdAt = value;
            return this;
        }

        public Album build() {
            return new Album(this);
        }
    }
}
