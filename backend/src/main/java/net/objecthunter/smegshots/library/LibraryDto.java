package net.objecthunter.smegshots.library;

import java.time.Instant;
import java.util.UUID;

public record LibraryDto(
        UUID id,
        UUID ownerId,
        String ownerUsername,
        String name,
        String path,
        int fileCount,
        Instant lastScanStartedAt,
        Instant lastScanFinishedAt,
        String lastScanError,
        boolean scanning,
        long errorCount,
        long duplicateCount) {

    public static LibraryDto from(final ExternalLibrary library, final String ownerUsername, final boolean scanning,
                                  final long errorCount, final long duplicateCount) {
        return LibraryDto.builder()
                .id(library.getId())
                .ownerId(library.getOwnerId())
                .ownerUsername(ownerUsername)
                .name(library.getName())
                .path(library.getPath())
                .fileCount(library.getFileCount())
                .lastScanStartedAt(library.getLastScanStartedAt())
                .lastScanFinishedAt(library.getLastScanFinishedAt())
                .lastScanError(library.getLastScanError())
                .scanning(scanning)
                .errorCount(errorCount)
                .duplicateCount(duplicateCount)
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UUID id;
        private UUID ownerId;
        private String ownerUsername;
        private String name;
        private String path;
        private int fileCount;
        private Instant lastScanStartedAt;
        private Instant lastScanFinishedAt;
        private String lastScanError;
        private boolean scanning;
        private long errorCount;
        private long duplicateCount;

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

        public Builder ownerUsername(final String value) {
            this.ownerUsername = value;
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

        public Builder fileCount(final int value) {
            this.fileCount = value;
            return this;
        }

        public Builder lastScanStartedAt(final Instant value) {
            this.lastScanStartedAt = value;
            return this;
        }

        public Builder lastScanFinishedAt(final Instant value) {
            this.lastScanFinishedAt = value;
            return this;
        }

        public Builder lastScanError(final String value) {
            this.lastScanError = value;
            return this;
        }

        public Builder scanning(final boolean value) {
            this.scanning = value;
            return this;
        }

        public Builder errorCount(final long value) {
            this.errorCount = value;
            return this;
        }

        public Builder duplicateCount(final long value) {
            this.duplicateCount = value;
            return this;
        }

        public LibraryDto build() {
            return new LibraryDto(id, ownerId, ownerUsername, name, path, fileCount, lastScanStartedAt,
                    lastScanFinishedAt, lastScanError, scanning, errorCount, duplicateCount);
        }
    }
}
