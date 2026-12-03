package net.objecthunter.smegshots.asset;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import net.objecthunter.smegshots.media.MediaKind;

public record AssetDto(
        UUID id,
        AssetStatus status,
        MediaKind mediaKind,
        String mimeType,
        String fileName,
        long sizeBytes,
        Integer width,
        Integer height,
        Long durationMs,
        Instant takenAt,
        LocalDateTime takenAtLocal,
        String cameraMake,
        String cameraModel,
        Double latitude,
        Double longitude,
        String checksum,
        String deviceId,
        String deviceAssetId,
        boolean hasThumbnail,
        AssetSource source,
        UUID libraryId,
        boolean deletable,
        boolean hidden,
        int rating,
        Instant createdAt,
        Instant updatedAt,
        Instant trashedAt,
        Instant deletedAt,
        UUID ownerId,
        String ownerName,
        boolean shared,
        Integer originalWidth,
        Integer originalHeight,
        boolean edited,
        Instant editedAt,
        int contentVersion,
        boolean editable) {

    /** The owner's own view. */
    public static AssetDto from(final Asset asset) {
        return forViewer(asset, asset.getOwnerId(), Map.of());
    }

    /**
     * As seen by {@code viewer}. Someone else's asset is read-only for them: not deletable or editable, no device or
     * library details, {@code ownerName} looked up in {@code ownerNames}. {@code width}/{@code height} are the effective
     * (edited, if edited) dimensions; size, checksum and MIME type always describe the original.
     */
    public static AssetDto forViewer(final Asset asset, final UUID viewer, final Map<UUID, String> ownerNames) {
        final boolean shared = !asset.getOwnerId().equals(viewer);
        final boolean edited = asset.isEdited();
        return AssetDto.builder()
                .id(asset.getId())
                .status(asset.getStatus())
                .mediaKind(asset.getMediaKind())
                .mimeType(asset.getMimeType())
                .fileName(asset.getOriginalFileName())
                .sizeBytes(asset.getSizeBytes())
                .width(edited ? asset.getEditedWidth() : asset.getWidth())
                .height(edited ? asset.getEditedHeight() : asset.getHeight())
                .durationMs(asset.getDurationMs())
                .takenAt(asset.getTakenAt())
                .takenAtLocal(asset.getTakenAtLocal())
                .cameraMake(asset.getCameraMake())
                .cameraModel(asset.getCameraModel())
                .latitude(asset.getLatitude())
                .longitude(asset.getLongitude())
                .checksum(asset.getChecksum())
                .deviceId(shared ? null : asset.getDeviceId())
                .deviceAssetId(shared ? null : asset.getDeviceAssetId())
                .hasThumbnail(asset.hasThumbnail())
                .source(asset.getSource())
                .libraryId(shared ? null : asset.getLibraryId())
                .deletable(!shared && asset.isDeletable())
                .hidden(asset.isHidden())
                .rating(asset.getRating())
                .createdAt(asset.getCreatedAt())
                .updatedAt(asset.getUpdatedAt())
                .trashedAt(asset.getTrashedAt())
                .deletedAt(asset.getDeletedAt())
                .ownerId(asset.getOwnerId())
                .ownerName(shared ? ownerNames.get(asset.getOwnerId()) : null)
                .shared(shared)
                .originalWidth(asset.getWidth())
                .originalHeight(asset.getHeight())
                .edited(edited)
                .editedAt(asset.getEditedAt())
                .contentVersion(asset.getContentVersion())
                .editable(!shared && asset.isEditable())
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UUID id;
        private AssetStatus status;
        private MediaKind mediaKind;
        private String mimeType;
        private String fileName;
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
        private String checksum;
        private String deviceId;
        private String deviceAssetId;
        private boolean hasThumbnail;
        private AssetSource source;
        private UUID libraryId;
        private boolean deletable;
        private boolean hidden;
        private int rating;
        private Instant createdAt;
        private Instant updatedAt;
        private Instant trashedAt;
        private Instant deletedAt;
        private UUID ownerId;
        private String ownerName;
        private boolean shared;
        private Integer originalWidth;
        private Integer originalHeight;
        private boolean edited;
        private Instant editedAt;
        private int contentVersion;
        private boolean editable;

        private Builder() {
        }

        public Builder id(final UUID value) {
            this.id = value;
            return this;
        }

        public Builder status(final AssetStatus value) {
            this.status = value;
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

        public Builder fileName(final String value) {
            this.fileName = value;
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

        public Builder checksum(final String value) {
            this.checksum = value;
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

        public Builder hasThumbnail(final boolean value) {
            this.hasThumbnail = value;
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

        public Builder deletable(final boolean value) {
            this.deletable = value;
            return this;
        }

        public Builder hidden(final boolean value) {
            this.hidden = value;
            return this;
        }

        public Builder rating(final int value) {
            this.rating = value;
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

        public Builder trashedAt(final Instant value) {
            this.trashedAt = value;
            return this;
        }

        public Builder deletedAt(final Instant value) {
            this.deletedAt = value;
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

        public Builder originalWidth(final Integer value) {
            this.originalWidth = value;
            return this;
        }

        public Builder originalHeight(final Integer value) {
            this.originalHeight = value;
            return this;
        }

        public Builder edited(final boolean value) {
            this.edited = value;
            return this;
        }

        public Builder editedAt(final Instant value) {
            this.editedAt = value;
            return this;
        }

        public Builder contentVersion(final int value) {
            this.contentVersion = value;
            return this;
        }

        public Builder editable(final boolean value) {
            this.editable = value;
            return this;
        }

        public AssetDto build() {
            return new AssetDto(id, status, mediaKind, mimeType, fileName, sizeBytes, width, height, durationMs,
                    takenAt, takenAtLocal, cameraMake, cameraModel, latitude, longitude, checksum, deviceId,
                    deviceAssetId, hasThumbnail, source, libraryId, deletable, hidden, rating, createdAt, updatedAt,
                    trashedAt, deletedAt, ownerId, ownerName, shared, originalWidth, originalHeight, edited, editedAt,
                    contentVersion, editable);
        }
    }
}
