package net.objecthunter.smegshots.user;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
public class User {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(nullable = false)
    private boolean admin;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected User() {
    }

    private User(final Builder builder) {
        this.id = builder.id;
        this.username = builder.username;
        this.passwordHash = builder.passwordHash;
        this.displayName = builder.displayName;
        this.admin = builder.admin;
        this.createdAt = builder.createdAt;
    }

    public static Builder builder() {
        return new Builder();
    }

    public void changePassword(final String newPasswordHash) {
        this.passwordHash = newPasswordHash;
    }

    public void update(final String newUsername, final String newDisplayName, final boolean newAdmin) {
        this.username = newUsername;
        this.displayName = newDisplayName;
        this.admin = newAdmin;
    }

    public UUID getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getDisplayName() {
        return displayName;
    }

    public boolean isAdmin() {
        return admin;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public static final class Builder {
        private UUID id;
        private String username;
        private String passwordHash;
        private String displayName;
        private boolean admin;
        private Instant createdAt;

        private Builder() {
        }

        public Builder id(final UUID value) {
            this.id = value;
            return this;
        }

        public Builder username(final String value) {
            this.username = value;
            return this;
        }

        public Builder passwordHash(final String value) {
            this.passwordHash = value;
            return this;
        }

        public Builder displayName(final String value) {
            this.displayName = value;
            return this;
        }

        public Builder admin(final boolean value) {
            this.admin = value;
            return this;
        }

        public Builder createdAt(final Instant value) {
            this.createdAt = value;
            return this;
        }

        public User build() {
            return new User(this);
        }
    }
}
