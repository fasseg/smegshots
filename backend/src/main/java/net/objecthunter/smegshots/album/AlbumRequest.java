package net.objecthunter.smegshots.album;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Create and update payload; {@code coverAssetId} null keeps the automatic cover. {@code hidden} only applies on create. */
public record AlbumRequest(
        @NotBlank @Size(max = 128) String name,
        @Size(max = 1024) String description,
        UUID coverAssetId,
        Boolean hidden) {

    public boolean createHidden() {
        return Boolean.TRUE.equals(hidden);
    }
}
