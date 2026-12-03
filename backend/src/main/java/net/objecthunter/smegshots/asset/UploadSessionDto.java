package net.objecthunter.smegshots.asset;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** {@code offset} is the number of bytes the server has stored; the next chunk starts there. */
public record UploadSessionDto(UUID id, String checksum, String fileName, long size, long offset, Instant expiresAt) {

    public static UploadSessionDto from(final UploadSession session, final long offset, final Duration ttl) {
        return UploadSessionDto.builder()
                .id(session.getId())
                .checksum(session.getChecksum())
                .fileName(session.getFileName())
                .size(session.getSize())
                .offset(offset)
                .expiresAt(session.expiresAt(ttl))
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UUID id;
        private String checksum;
        private String fileName;
        private long size;
        private long offset;
        private Instant expiresAt;

        private Builder() {
        }

        public Builder id(final UUID value) {
            this.id = value;
            return this;
        }

        public Builder checksum(final String value) {
            this.checksum = value;
            return this;
        }

        public Builder fileName(final String value) {
            this.fileName = value;
            return this;
        }

        public Builder size(final long value) {
            this.size = value;
            return this;
        }

        public Builder offset(final long value) {
            this.offset = value;
            return this;
        }

        public Builder expiresAt(final Instant value) {
            this.expiresAt = value;
            return this;
        }

        public UploadSessionDto build() {
            return new UploadSessionDto(id, checksum, fileName, size, offset, expiresAt);
        }
    }
}
