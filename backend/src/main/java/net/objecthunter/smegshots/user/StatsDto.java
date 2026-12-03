package net.objecthunter.smegshots.user;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Per-user library figures plus what the server disk has left. */
public record StatsDto(
        long photos,
        long videos,
        long trashed,
        long hidden,
        long uploadedBytes,
        long externalBytes,
        long storageTotalBytes,
        long storageFreeBytes,
        List<LibrarySummary> libraries,
        ServerInfo server) {

    /** {@code port} is 0 until the web server has started; addresses exclude loopback and link-local. */
    public record ServerInfo(String hostname, int port, List<String> addresses) {
    }

    public record LibrarySummary(UUID id, String name, String path, int fileCount, Instant lastScanFinishedAt, String lastScanError) {

        public static Builder builder() {
            return new Builder();
        }

        public static final class Builder {
            private UUID id;
            private String name;
            private String path;
            private int fileCount;
            private Instant lastScanFinishedAt;
            private String lastScanError;

            private Builder() {
            }

            public Builder id(final UUID value) {
                this.id = value;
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

            public Builder lastScanFinishedAt(final Instant value) {
                this.lastScanFinishedAt = value;
                return this;
            }

            public Builder lastScanError(final String value) {
                this.lastScanError = value;
                return this;
            }

            public LibrarySummary build() {
                return new LibrarySummary(id, name, path, fileCount, lastScanFinishedAt, lastScanError);
            }
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private long photos;
        private long videos;
        private long trashed;
        private long hidden;
        private long uploadedBytes;
        private long externalBytes;
        private long storageTotalBytes;
        private long storageFreeBytes;
        private List<LibrarySummary> libraries;
        private ServerInfo server;

        private Builder() {
        }

        public Builder photos(final long value) {
            this.photos = value;
            return this;
        }

        public Builder videos(final long value) {
            this.videos = value;
            return this;
        }

        public Builder trashed(final long value) {
            this.trashed = value;
            return this;
        }

        public Builder hidden(final long value) {
            this.hidden = value;
            return this;
        }

        public Builder uploadedBytes(final long value) {
            this.uploadedBytes = value;
            return this;
        }

        public Builder externalBytes(final long value) {
            this.externalBytes = value;
            return this;
        }

        public Builder storageTotalBytes(final long value) {
            this.storageTotalBytes = value;
            return this;
        }

        public Builder storageFreeBytes(final long value) {
            this.storageFreeBytes = value;
            return this;
        }

        public Builder libraries(final List<LibrarySummary> value) {
            this.libraries = value;
            return this;
        }

        public Builder server(final ServerInfo value) {
            this.server = value;
            return this;
        }

        public StatsDto build() {
            return new StatsDto(photos, videos, trashed, hidden, uploadedBytes, externalBytes, storageTotalBytes,
                    storageFreeBytes, libraries, server);
        }
    }
}
