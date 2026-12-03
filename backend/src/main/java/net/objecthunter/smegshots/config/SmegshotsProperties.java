package net.objecthunter.smegshots.config;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "smegshots")
public record SmegshotsProperties(
        @DefaultValue Storage storage,
        @DefaultValue Trash trash,
        @DefaultValue Media media,
        @DefaultValue Admin admin,
        @DefaultValue Cors cors,
        @DefaultValue Libraries libraries,
        @DefaultValue Uploads uploads,
        @DefaultValue Backup backup,
        @DefaultValue MapSettings map,
        @DefaultValue Auth auth) {

    public record Storage(@DefaultValue("./data") Path root) {
    }

    public record Trash(@DefaultValue("30d") Duration retention) {
    }

    public record Media(
            @DefaultValue("ffmpeg") String ffmpegPath,
            @DefaultValue("ffprobe") String ffprobePath,
            @DefaultValue("exiftool") String exiftoolPath,
            @DefaultValue("400") int thumbnailSize,
            @DefaultValue("1600") int previewSize,
            @DefaultValue("1280") int tvWidth,
            @DefaultValue("720") int tvHeight) {

        public static Builder builder() {
            return new Builder();
        }

        public static final class Builder {
            private String ffmpegPath;
            private String ffprobePath;
            private String exiftoolPath;
            private int thumbnailSize;
            private int previewSize;
            private int tvWidth;
            private int tvHeight;

            private Builder() {
            }

            public Builder ffmpegPath(final String value) {
                this.ffmpegPath = value;
                return this;
            }

            public Builder ffprobePath(final String value) {
                this.ffprobePath = value;
                return this;
            }

            public Builder exiftoolPath(final String value) {
                this.exiftoolPath = value;
                return this;
            }

            public Builder thumbnailSize(final int value) {
                this.thumbnailSize = value;
                return this;
            }

            public Builder previewSize(final int value) {
                this.previewSize = value;
                return this;
            }

            public Builder tvWidth(final int value) {
                this.tvWidth = value;
                return this;
            }

            public Builder tvHeight(final int value) {
                this.tvHeight = value;
                return this;
            }

            public Media build() {
                return new Media(ffmpegPath, ffprobePath, exiftoolPath, thumbnailSize, previewSize, tvWidth, tvHeight);
            }
        }
    }

    public record Admin(@DefaultValue("") String initialPassword) {
    }

    public record Libraries(@DefaultValue("1h") Duration scanInterval) {
    }

    /** Resumable upload sessions expire this long after their last activity. */
    public record Uploads(@DefaultValue("7d") Duration sessionTtl) {
    }

    /** Programs the admin's backup runs; restic does the work, pg_dump adds the database, ssh-keygen makes the SFTP key. */
    public record Backup(
            @DefaultValue("restic") String resticPath,
            @DefaultValue("pg_dump") String pgDumpPath,
            @DefaultValue("ssh-keygen") String sshKeygenPath) {
    }

    /** The style (a MapLibre style URL) of the map background, which the apps load from its provider themselves. */
    public record MapSettings(@DefaultValue("https://tiles.openfreemap.org/styles/dark") String styleUrl) {
    }

    /**
     * Sign-in limits. A token unused for {@code tokenIdleTimeout} stops working. More than {@code maxFailedLogins}
     * wrong passwords for one user name from one address within {@code failedLoginWindow} block further tries from
     * there until the old ones are older than the window; five times as many for one user name from anywhere block
     * that name.
     */
    public record Auth(
            @DefaultValue("90d") Duration tokenIdleTimeout,
            @DefaultValue("10") int maxFailedLogins,
            @DefaultValue("15m") Duration failedLoginWindow) {
    }

    public record Cors(List<String> allowedOrigins) {

        public List<String> origins() {
            return allowedOrigins == null ? List.of() : allowedOrigins.stream().filter(o -> !o.isBlank()).toList();
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private Storage storage;
        private Trash trash;
        private Media media;
        private Admin admin;
        private Cors cors;
        private Libraries libraries;
        private Uploads uploads;
        private Backup backup;
        private MapSettings map;
        private Auth auth;

        private Builder() {
        }

        public Builder storage(final Storage value) {
            this.storage = value;
            return this;
        }

        public Builder trash(final Trash value) {
            this.trash = value;
            return this;
        }

        public Builder media(final Media value) {
            this.media = value;
            return this;
        }

        public Builder admin(final Admin value) {
            this.admin = value;
            return this;
        }

        public Builder cors(final Cors value) {
            this.cors = value;
            return this;
        }

        public Builder libraries(final Libraries value) {
            this.libraries = value;
            return this;
        }

        public Builder uploads(final Uploads value) {
            this.uploads = value;
            return this;
        }

        public Builder backup(final Backup value) {
            this.backup = value;
            return this;
        }

        public Builder map(final MapSettings value) {
            this.map = value;
            return this;
        }

        public Builder auth(final Auth value) {
            this.auth = value;
            return this;
        }

        public SmegshotsProperties build() {
            return new SmegshotsProperties(storage, trash, media, admin, cors, libraries, uploads, backup, map, auth);
        }
    }
}
