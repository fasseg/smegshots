package net.objecthunter.smegshots.media;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * EXIF facts about a photo; any object field may be null. Dimensions are already corrected for orientation.
 * {@code rating} is the embedded star rating, 0 when the file has none. {@code fallbackDate} is a weaker embedded date
 * for files without a capture date.
 */
public record ExtractedPhotoMetadata(
        Integer width,
        Integer height,
        String cameraMake,
        String cameraModel,
        Double latitude,
        Double longitude,
        LocalDateTime takenAtLocal,
        ZoneOffset takenAtOffset,
        CaptureDates.Fallback fallbackDate,
        int rating) {

    public static ExtractedPhotoMetadata empty() {
        return ExtractedPhotoMetadata.builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private Integer width;
        private Integer height;
        private String cameraMake;
        private String cameraModel;
        private Double latitude;
        private Double longitude;
        private LocalDateTime takenAtLocal;
        private ZoneOffset takenAtOffset;
        private CaptureDates.Fallback fallbackDate;
        private int rating;

        private Builder() {
        }

        public Builder width(final Integer value) {
            this.width = value;
            return this;
        }

        public Builder height(final Integer value) {
            this.height = value;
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

        public Builder takenAtLocal(final LocalDateTime value) {
            this.takenAtLocal = value;
            return this;
        }

        public Builder takenAtOffset(final ZoneOffset value) {
            this.takenAtOffset = value;
            return this;
        }

        public Builder fallbackDate(final CaptureDates.Fallback value) {
            this.fallbackDate = value;
            return this;
        }

        public Builder rating(final int value) {
            this.rating = value;
            return this;
        }

        public ExtractedPhotoMetadata build() {
            return new ExtractedPhotoMetadata(width, height, cameraMake, cameraModel, latitude, longitude, takenAtLocal,
                    takenAtOffset, fallbackDate, rating);
        }
    }
}
