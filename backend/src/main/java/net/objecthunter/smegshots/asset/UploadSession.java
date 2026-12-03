package net.objecthunter.smegshots.asset;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A resumable upload in progress. The bytes live in a part file; its length is the session's offset. */
@Entity
@Table(name = "upload_sessions")
public class UploadSession {

    @Id
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(nullable = false)
    private String checksum;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "mime_type", nullable = false)
    private String mimeType;

    @Column(name = "taken_at")
    private Instant takenAt;

    @Column(name = "time_zone")
    private String timeZone;

    @Column(name = "device_id")
    private String deviceId;

    @Column(name = "device_asset_id")
    private String deviceAssetId;

    @Column(nullable = false)
    private long size;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UploadSession() {
    }

    private UploadSession(final Builder builder) {
        this.id = builder.id;
        this.ownerId = builder.ownerId;
        this.size = builder.size;
        this.createdAt = builder.createdAt;
        apply(builder.metadata, builder.createdAt);
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Takes the latest metadata from a resumed create and extends the expiry. */
    public void refresh(final UploadMetadata metadata, final Instant now) {
        apply(metadata, now);
    }

    public void touch(final Instant now) {
        this.updatedAt = now;
    }

    private void apply(final UploadMetadata metadata, final Instant now) {
        this.checksum = metadata.checksum();
        this.fileName = metadata.fileName();
        this.mimeType = metadata.mimeType();
        this.takenAt = metadata.takenAt();
        this.timeZone = metadata.timeZone();
        this.deviceId = metadata.deviceId();
        this.deviceAssetId = metadata.deviceAssetId();
        this.updatedAt = now;
    }

    public UploadMetadata metadata() {
        return UploadMetadata.builder()
                .checksum(checksum)
                .fileName(fileName)
                .mimeType(mimeType)
                .takenAt(takenAt)
                .timeZone(timeZone)
                .deviceId(deviceId)
                .deviceAssetId(deviceAssetId)
                .build();
    }

    public Instant expiresAt(final Duration ttl) {
        return updatedAt.plus(ttl);
    }

    public boolean isExpired(final Instant now, final Duration ttl) {
        return !expiresAt(ttl).isAfter(now);
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getChecksum() {
        return checksum;
    }

    public String getFileName() {
        return fileName;
    }

    public long getSize() {
        return size;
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
        private UploadMetadata metadata;
        private long size;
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

        public Builder metadata(final UploadMetadata value) {
            this.metadata = value;
            return this;
        }

        public Builder size(final long value) {
            this.size = value;
            return this;
        }

        public Builder createdAt(final Instant value) {
            this.createdAt = value;
            return this;
        }

        public UploadSession build() {
            return new UploadSession(this);
        }
    }
}
