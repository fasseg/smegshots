package net.objecthunter.smegshots.edit;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The saved edit of an asset: the client's recipe and the rendered JPEG it produced. */
@Entity
@Table(name = "asset_edits")
public class AssetEdit {

    @Id
    @Column(name = "asset_id")
    private UUID assetId;

    /** Opaque JSON object, stored verbatim. */
    @Column(nullable = false, columnDefinition = "text")
    private String recipe;

    /** Relative to the storage root. */
    @Column(name = "file_path", nullable = false)
    private String filePath;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(nullable = false)
    private int width;

    @Column(nullable = false)
    private int height;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AssetEdit() {
    }

    private AssetEdit(final Builder builder) {
        this.assetId = builder.assetId;
        this.recipe = builder.recipe;
        this.filePath = builder.filePath;
        this.sizeBytes = builder.sizeBytes;
        this.width = builder.width;
        this.height = builder.height;
        this.createdAt = builder.now;
        this.updatedAt = builder.now;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Replaces the content with a newer save of the same asset. */
    public void replace(final AssetEdit newer) {
        this.recipe = newer.recipe;
        this.filePath = newer.filePath;
        this.sizeBytes = newer.sizeBytes;
        this.width = newer.width;
        this.height = newer.height;
        this.updatedAt = newer.updatedAt;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public String getRecipe() {
        return recipe;
    }

    public String getFilePath() {
        return filePath;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public static final class Builder {
        private UUID assetId;
        private String recipe;
        private String filePath;
        private long sizeBytes;
        private int width;
        private int height;
        private Instant now;

        private Builder() {
        }

        public Builder assetId(final UUID value) {
            this.assetId = value;
            return this;
        }

        public Builder recipe(final String value) {
            this.recipe = value;
            return this;
        }

        public Builder filePath(final String value) {
            this.filePath = value;
            return this;
        }

        public Builder sizeBytes(final long value) {
            this.sizeBytes = value;
            return this;
        }

        public Builder width(final int value) {
            this.width = value;
            return this;
        }

        public Builder height(final int value) {
            this.height = value;
            return this;
        }

        /** Creation and update time. */
        public Builder now(final Instant value) {
            this.now = value;
            return this;
        }

        public AssetEdit build() {
            return new AssetEdit(this);
        }
    }
}
