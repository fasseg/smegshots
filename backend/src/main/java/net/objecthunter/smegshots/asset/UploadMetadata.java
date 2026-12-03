package net.objecthunter.smegshots.asset;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;

import net.objecthunter.smegshots.error.BadRequestException;
import net.objecthunter.smegshots.media.MediaKind;
import net.objecthunter.smegshots.media.RawFormats;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** JSON part of an upload request. {@code takenAt} and {@code timeZone} come from the device's media store. */
public record UploadMetadata(
        @NotBlank @Pattern(regexp = "[0-9a-fA-F]{64}") String checksum,
        @NotBlank @Size(max = 255) String fileName,
        @NotBlank @Size(max = 64) String mimeType,
        Instant takenAt,
        @Size(max = 64) String timeZone,
        @Size(max = 64) String deviceId,
        @Size(max = 64) String deviceAssetId) {

    /** Browsers report RAW files as empty or octet-stream; the file name then decides. */
    public UploadMetadata withEffectiveMimeType() {
        final boolean media = mimeType != null && (mimeType.startsWith("image/") || mimeType.startsWith("video/"));
        final boolean rawByName = RawFormats.mimeTypeFor(fileName).isPresent();
        if (media && !rawByName) {
            return this;
        }
        return MediaKind.mimeTypeForFile(fileName)
                .map(derived -> UploadMetadata.builder()
                        .checksum(checksum)
                        .fileName(fileName)
                        .mimeType(derived)
                        .takenAt(takenAt)
                        .timeZone(timeZone)
                        .deviceId(deviceId)
                        .deviceAssetId(deviceAssetId)
                        .build())
                .orElse(this);
    }

    public UploadMetadata withLowerCaseChecksum() {
        return UploadMetadata.builder()
                .checksum(checksum.toLowerCase(Locale.ROOT))
                .fileName(fileName)
                .mimeType(mimeType)
                .takenAt(takenAt)
                .timeZone(timeZone)
                .deviceId(deviceId)
                .deviceAssetId(deviceAssetId)
                .build();
    }

    public ZoneId zone() {
        if (timeZone == null || timeZone.isBlank()) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(timeZone);
        } catch (final DateTimeException e) {
            throw new BadRequestException("Unknown time zone: " + timeZone);
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String checksum;
        private String fileName;
        private String mimeType;
        private Instant takenAt;
        private String timeZone;
        private String deviceId;
        private String deviceAssetId;

        private Builder() {
        }

        public Builder checksum(final String value) {
            this.checksum = value;
            return this;
        }

        public Builder fileName(final String value) {
            this.fileName = value;
            return this;
        }

        public Builder mimeType(final String value) {
            this.mimeType = value;
            return this;
        }

        public Builder takenAt(final Instant value) {
            this.takenAt = value;
            return this;
        }

        public Builder timeZone(final String value) {
            this.timeZone = value;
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

        public UploadMetadata build() {
            return new UploadMetadata(checksum, fileName, mimeType, takenAt, timeZone, deviceId, deviceAssetId);
        }
    }
}
