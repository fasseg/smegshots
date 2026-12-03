package net.objecthunter.smegshots.auth;

import java.util.UUID;

/** Security principal resolved from a bearer token. */
public record AuthenticatedUser(UUID id, String username, boolean admin, UUID tokenId) {
    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UUID id;
        private String username;
        private boolean admin;
        private UUID tokenId;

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

        public Builder admin(final boolean value) {
            this.admin = value;
            return this;
        }

        public Builder tokenId(final UUID value) {
            this.tokenId = value;
            return this;
        }

        public AuthenticatedUser build() {
            return new AuthenticatedUser(id, username, admin, tokenId);
        }
    }
}
