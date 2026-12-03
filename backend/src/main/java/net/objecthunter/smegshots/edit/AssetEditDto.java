package net.objecthunter.smegshots.edit;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonRawValue;
import net.objecthunter.smegshots.asset.Asset;

/** A saved edit; {@code recipe} is the JSON object the client stored, returned verbatim. */
public record AssetEditDto(
        UUID assetId,
        int contentVersion,
        Instant editedAt,
        int width,
        int height,
        long sizeBytes,
        @JsonRawValue String recipe) {

    public static AssetEditDto of(final Asset asset, final AssetEdit edit) {
        return AssetEditDto.builder()
                .assetId(asset.getId())
                .contentVersion(asset.getContentVersion())
                .editedAt(asset.getEditedAt())
                .width(edit.getWidth())
                .height(edit.getHeight())
                .sizeBytes(edit.getSizeBytes())
                .recipe(edit.getRecipe())
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UUID assetId;
        private int contentVersion;
        private Instant editedAt;
        private int width;
        private int height;
        private long sizeBytes;
        private String recipe;

        private Builder() {
        }

        public Builder assetId(final UUID value) {
            this.assetId = value;
            return this;
        }

        public Builder contentVersion(final int value) {
            this.contentVersion = value;
            return this;
        }

        public Builder editedAt(final Instant value) {
            this.editedAt = value;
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

        public Builder sizeBytes(final long value) {
            this.sizeBytes = value;
            return this;
        }

        public Builder recipe(final String value) {
            this.recipe = value;
            return this;
        }

        public AssetEditDto build() {
            return new AssetEditDto(assetId, contentVersion, editedAt, width, height, sizeBytes, recipe);
        }
    }
}
