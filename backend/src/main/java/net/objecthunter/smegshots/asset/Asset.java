package net.objecthunter.smegshots.asset;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import net.objecthunter.smegshots.media.MediaKind;
import net.objecthunter.smegshots.media.RawFormats;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "assets")
public class Asset {

    private static final Set<String> EDITABLE_MIME_TYPES =
            Set.of("image/jpeg", "image/png", "image/heic", "image/heif", "image/webp");

    @Id
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(nullable = false)
    private String checksum;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AssetStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "media_kind", nullable = false)
    private MediaKind mediaKind;

    @Column(name = "mime_type", nullable = false)
    private String mimeType;

    @Column(name = "original_file_name", nullable = false)
    private String originalFileName;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    private Integer width;

    private Integer height;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "taken_at", nullable = false)
    private Instant takenAt;

    @Column(name = "taken_at_local", nullable = false)
    private LocalDateTime takenAtLocal;

    @Column(name = "camera_make")
    private String cameraMake;

    @Column(name = "camera_model")
    private String cameraModel;

    private Double latitude;

    private Double longitude;

    @Column(name = "device_id")
    private String deviceId;

    @Column(name = "device_asset_id")
    private String deviceAssetId;

    @Column(name = "original_path")
    private String originalPath;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AssetSource source;

    @Column(name = "library_id")
    private UUID libraryId;

    @Column(name = "file_modified_at")
    private Instant fileModifiedAt;

    @Column(name = "has_thumbnail", nullable = false)
    private boolean hasThumbnail;

    @Column(nullable = false)
    private boolean hidden;

    @Column(nullable = false)
    private int rating;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "trashed_at")
    private Instant trashedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "edited_at")
    private Instant editedAt;

    @Column(name = "edited_width")
    private Integer editedWidth;

    @Column(name = "edited_height")
    private Integer editedHeight;

    /** Bumped on every edit save and revert; versions derivative URLs. Never decreases. */
    @Column(name = "content_version", nullable = false)
    private int contentVersion;

    protected Asset() {
    }

    private Asset(final Builder builder) {
        this.id = builder.id;
        this.ownerId = builder.ownerId;
        this.checksum = builder.checksum;
        this.status = AssetStatus.ACTIVE;
        this.mediaKind = builder.mediaKind;
        this.mimeType = builder.mimeType;
        this.originalFileName = builder.originalFileName;
        this.sizeBytes = builder.sizeBytes;
        this.width = builder.width;
        this.height = builder.height;
        this.durationMs = builder.durationMs;
        this.takenAt = builder.takenAt;
        this.takenAtLocal = builder.takenAtLocal;
        this.cameraMake = builder.cameraMake;
        this.cameraModel = builder.cameraModel;
        this.latitude = builder.latitude;
        this.longitude = builder.longitude;
        this.deviceId = builder.deviceId;
        this.deviceAssetId = builder.deviceAssetId;
        this.originalPath = builder.originalPath;
        this.source = builder.source;
        this.libraryId = builder.libraryId;
        this.fileModifiedAt = builder.fileModifiedAt;
        this.hasThumbnail = builder.hasThumbnail;
        this.rating = builder.rating;
        this.createdAt = builder.createdAt;
        this.updatedAt = builder.createdAt;
    }

    public static Builder builder() {
        return new Builder();
    }

    public void trash(final Instant now) {
        this.status = AssetStatus.TRASHED;
        this.trashedAt = now;
        this.updatedAt = now;
    }

    public void restore(final Instant now) {
        this.status = AssetStatus.ACTIVE;
        this.trashedAt = null;
        this.updatedAt = now;
    }

    /** Turns the row into a tombstone; the caller removes the files. */
    public void markDeleted(final Instant now) {
        this.status = AssetStatus.DELETED;
        this.deletedAt = now;
        this.updatedAt = now;
        this.originalPath = null;
        this.hasThumbnail = false;
        if (isEdited()) {
            dropEdit();
        }
    }

    /** Records a saved edit; {@code w}/{@code h} are the edited image's dimensions. */
    public void applyEdit(final int w, final int h, final Instant now) {
        this.editedAt = now;
        this.editedWidth = w;
        this.editedHeight = h;
        this.contentVersion++;
        this.updatedAt = now;
    }

    /** Back to the original; still a content change for clients. */
    public void clearEdit(final Instant now) {
        dropEdit();
        this.updatedAt = now;
    }

    private void dropEdit() {
        this.editedAt = null;
        this.editedWidth = null;
        this.editedHeight = null;
        this.contentVersion++;
    }

    public boolean isEdited() {
        return editedAt != null;
    }

    /** Own photos in a format clients can edit; RAW only while an embedded preview (or an edit) exists. */
    public boolean isEditable() {
        if (mediaKind != MediaKind.PHOTO || status == AssetStatus.DELETED) {
            return false;
        }
        if (EDITABLE_MIME_TYPES.contains(mimeType.toLowerCase(Locale.ROOT))) {
            return true;
        }
        return RawFormats.isRawMimeType(mimeType) && (hasThumbnail || isEdited());
    }

    public void markThumbnail(final boolean present) {
        this.hasThumbnail = present;
    }

    /**
     * Records derivatives (and original dimensions, when they were unknown) produced after the fact; devices see it via
     * the change feed. Edited dimensions live apart and are never touched here.
     */
    public void derivativesReady(final Integer newWidth, final Integer newHeight, final Instant now) {
        this.hasThumbnail = true;
        if (this.width == null && newWidth != null) {
            this.width = newWidth;
            this.height = newHeight;
        }
        this.updatedAt = now;
    }

    /** Applies a re-read capture time; true when anything changed, which also bumps {@code updatedAt}. */
    public boolean correctCaptureTime(final Instant newTakenAt, final LocalDateTime newTakenAtLocal, final Instant now) {
        if (newTakenAt.equals(takenAt) && newTakenAtLocal.equals(takenAtLocal)) {
            return false;
        }
        this.takenAt = newTakenAt;
        this.takenAtLocal = newTakenAtLocal;
        this.updatedAt = now;
        return true;
    }

    /** Sets a position read later from the file unless one is stored; true when it was set, which bumps {@code updatedAt}. */
    public boolean fillLocation(final double newLatitude, final double newLongitude, final Instant now) {
        if (latitude != null || longitude != null) {
            return false;
        }
        this.latitude = newLatitude;
        this.longitude = newLongitude;
        this.updatedAt = now;
        return true;
    }

    /** 0 clears the rating, 1 to 5 are stars. */
    public void rate(final int value, final Instant now) {
        this.rating = value;
        this.updatedAt = now;
    }

    public int getRating() {
        return rating;
    }

    public void hide(final boolean value, final Instant now) {
        this.hidden = value;
        this.updatedAt = now;
    }

    /**
     * Re-indexes an external asset at its (possibly new) place in a library: a tombstone whose content reappeared
     * becomes active, a moved file keeps its state, so one in the trash stays there.
     */
    public void reactivate(final Instant now, final UUID library, final String relativePath, final Instant modifiedAt) {
        if (this.status != AssetStatus.TRASHED) {
            this.status = AssetStatus.ACTIVE;
            this.trashedAt = null;
        }
        this.deletedAt = null;
        this.libraryId = library;
        this.originalPath = relativePath;
        this.fileModifiedAt = modifiedAt;
        this.updatedAt = now;
    }

    /**
     * Whether the files can be deleted for good. Only uploads can; external library files are read-only, so they can
     * be moved to the trash and back but stay there until restored or removed from the library's directory.
     */
    public boolean isDeletable() {
        return source == AssetSource.UPLOAD;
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

    public AssetStatus getStatus() {
        return status;
    }

    public MediaKind getMediaKind() {
        return mediaKind;
    }

    public String getMimeType() {
        return mimeType;
    }

    public String getOriginalFileName() {
        return originalFileName;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public Integer getWidth() {
        return width;
    }

    public Integer getHeight() {
        return height;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public Instant getTakenAt() {
        return takenAt;
    }

    public LocalDateTime getTakenAtLocal() {
        return takenAtLocal;
    }

    public String getCameraMake() {
        return cameraMake;
    }

    public String getCameraModel() {
        return cameraModel;
    }

    public Double getLatitude() {
        return latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public String getDeviceAssetId() {
        return deviceAssetId;
    }

    public String getOriginalPath() {
        return originalPath;
    }

    public AssetSource getSource() {
        return source;
    }

    public UUID getLibraryId() {
        return libraryId;
    }

    public Instant getFileModifiedAt() {
        return fileModifiedAt;
    }

    public boolean hasThumbnail() {
        return hasThumbnail;
    }

    public boolean isHidden() {
        return hidden;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getTrashedAt() {
        return trashedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public Instant getEditedAt() {
        return editedAt;
    }

    public Integer getEditedWidth() {
        return editedWidth;
    }

    public Integer getEditedHeight() {
        return editedHeight;
    }

    public int getContentVersion() {
        return contentVersion;
    }

    public static final class Builder {
        private UUID id;
        private UUID ownerId;
        private String checksum;
        private MediaKind mediaKind;
        private String mimeType;
        private String originalFileName;
        private long sizeBytes;
        private Integer width;
        private Integer height;
        private Long durationMs;
        private Instant takenAt;
        private LocalDateTime takenAtLocal;
        private String cameraMake;
        private String cameraModel;
        private Double latitude;
        private Double longitude;
        private String deviceId;
        private String deviceAssetId;
        private String originalPath;
        private AssetSource source = AssetSource.UPLOAD;
        private UUID libraryId;
        private Instant fileModifiedAt;
        private boolean hasThumbnail;
        private int rating;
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

        public Builder checksum(final String value) {
            this.checksum = value;
            return this;
        }

        public Builder mediaKind(final MediaKind value) {
            this.mediaKind = value;
            return this;
        }

        public Builder mimeType(final String value) {
            this.mimeType = value;
            return this;
        }

        public Builder originalFileName(final String value) {
            this.originalFileName = value;
            return this;
        }

        public Builder sizeBytes(final long value) {
            this.sizeBytes = value;
            return this;
        }

        public Builder width(final Integer value) {
            this.width = value;
            return this;
        }

        public Builder height(final Integer value) {
            this.height = value;
            return this;
        }

        public Builder durationMs(final Long value) {
            this.durationMs = value;
            return this;
        }

        public Builder takenAt(final Instant value) {
            this.takenAt = value;
            return this;
        }

        public Builder takenAtLocal(final LocalDateTime value) {
            this.takenAtLocal = value;
            return this;
        }

        public Builder cameraMake(final String value) {
            this.cameraMake = value;
            return this;
        }

        public Builder cameraModel(final String value) {
            this.cameraModel = value;
            return this;
        }

        public Builder latitude(final Double value) {
            this.latitude = value;
            return this;
        }

        public Builder longitude(final Double value) {
            this.longitude = value;
            return this;
        }

        public Builder deviceId(final String value) {
            this.deviceId = value;
            return this;
        }

        public Builder deviceAssetId(final String value) {
            this.deviceAssetId = value;
            return this;
        }

        public Builder originalPath(final String value) {
            this.originalPath = value;
            return this;
        }

        public Builder source(final AssetSource value) {
            this.source = value;
            return this;
        }

        public Builder libraryId(final UUID value) {
            this.libraryId = value;
            return this;
        }

        public Builder fileModifiedAt(final Instant value) {
            this.fileModifiedAt = value;
            return this;
        }

        public Builder hasThumbnail(final boolean value) {
            this.hasThumbnail = value;
            return this;
        }

        /** Initial rating, as embedded in the file; 0 when it has none. */
        public Builder rating(final int value) {
            this.rating = value;
            return this;
        }

        public Builder createdAt(final Instant value) {
            this.createdAt = value;
            return this;
        }

        public Asset build() {
            return new Asset(this);
        }
    }
}
