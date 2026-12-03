package net.objecthunter.smegshots.library;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A read-only directory on the server whose media is indexed in place for one user. */
@Entity
@Table(name = "external_libraries")
public class ExternalLibrary {

    @Id
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, unique = true)
    private String path;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "last_scan_started_at")
    private Instant lastScanStartedAt;

    @Column(name = "last_scan_finished_at")
    private Instant lastScanFinishedAt;

    @Column(name = "last_scan_error")
    private String lastScanError;

    @Column(name = "file_count", nullable = false)
    private int fileCount;

    protected ExternalLibrary() {
    }

    private ExternalLibrary(final Builder builder) {
        this.id = builder.id;
        this.ownerId = builder.ownerId;
        this.name = builder.name;
        this.path = builder.path;
        this.createdAt = builder.createdAt;
    }

    public static Builder builder() {
        return new Builder();
    }

    public void scanStarted(final Instant now) {
        this.lastScanStartedAt = now;
    }

    public void scanFinished(final Instant now, final int files, final String error) {
        this.lastScanFinishedAt = now;
        this.fileCount = files;
        this.lastScanError = error;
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

    public String getPath() {
        return path;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getLastScanStartedAt() {
        return lastScanStartedAt;
    }

    public Instant getLastScanFinishedAt() {
        return lastScanFinishedAt;
    }

    public String getLastScanError() {
        return lastScanError;
    }

    public int getFileCount() {
        return fileCount;
    }

    public static final class Builder {
        private UUID id;
        private UUID ownerId;
        private String name;
        private String path;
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

        public Builder path(final String value) {
            this.path = value;
            return this;
        }

        public Builder createdAt(final Instant value) {
            this.createdAt = value;
            return this;
        }

        public ExternalLibrary build() {
            return new ExternalLibrary(this);
        }
    }
}
