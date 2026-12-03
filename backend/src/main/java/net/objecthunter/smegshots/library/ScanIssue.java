package net.objecthunter.smegshots.library;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One problem found by the latest scan of a library; replaced on every scan. */
@Entity
@Table(name = "library_scan_issues")
public class ScanIssue {

    public enum Kind {
        /** The file could not be indexed, or the scan stopped early (path is then the library root). */
        ERROR,
        /** Skipped because identical content already exists for the owner. */
        DUPLICATE
    }

    private static final int MAX_MESSAGE = 2048;
    private static final int MAX_PATH = 1024;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "library_id", nullable = false)
    private UUID libraryId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Kind kind;

    @Column(nullable = false)
    private String path;

    @Column(nullable = false)
    private String message;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected ScanIssue() {
    }

    private ScanIssue(final Builder builder) {
        this.libraryId = builder.libraryId;
        this.kind = builder.kind;
        this.path = truncate(builder.path, MAX_PATH);
        this.message = truncate(builder.message, MAX_MESSAGE);
        this.occurredAt = builder.occurredAt;
    }

    public static Builder builder() {
        return new Builder();
    }

    private static String truncate(final String value, final int max) {
        final String text = value == null ? "" : value;
        return text.length() > max ? text.substring(0, max) : text;
    }

    public Kind getKind() {
        return kind;
    }

    public String getPath() {
        return path;
    }

    public String getMessage() {
        return message;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public static final class Builder {
        private UUID libraryId;
        private Kind kind;
        private String path;
        private String message;
        private Instant occurredAt;

        private Builder() {
        }

        public Builder libraryId(final UUID value) {
            this.libraryId = value;
            return this;
        }

        public Builder kind(final Kind value) {
            this.kind = value;
            return this;
        }

        public Builder path(final String value) {
            this.path = value;
            return this;
        }

        public Builder message(final String value) {
            this.message = value;
            return this;
        }

        public Builder occurredAt(final Instant value) {
            this.occurredAt = value;
            return this;
        }

        public ScanIssue build() {
            return new ScanIssue(this);
        }
    }
}
