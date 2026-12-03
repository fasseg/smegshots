package net.objecthunter.smegshots.asset;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** Body of {@code POST /assets/uploads}: the {@link UploadMetadata} fields plus the total size in bytes. */
public record UploadSessionRequest(
        @NotBlank @Pattern(regexp = "[0-9a-fA-F]{64}") String checksum,
        @NotBlank @Size(max = 255) String fileName,
        @NotBlank @Size(max = 64) String mimeType,
        Instant takenAt,
        @Size(max = 64) String timeZone,
        @Size(max = 64) String deviceId,
        @Size(max = 64) String deviceAssetId,
        @NotNull @PositiveOrZero Long size) {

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
}
