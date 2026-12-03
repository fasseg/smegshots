package net.objecthunter.smegshots.user;

import java.time.Instant;
import java.util.UUID;

/**
 * The caller's account. The hidden-area fields are deprecated constants kept for older apps (PINs are client-side
 * now): {@code hiddenPinSet=false}, {@code hiddenUnlocked=true}, {@code hiddenUnlockedUntil=null},
 * {@code hiddenPinTag=null}.
 */
public record MeDto(
        UUID id,
        String username,
        String displayName,
        boolean admin,
        @Deprecated boolean hiddenPinSet,
        @Deprecated boolean hiddenUnlocked,
        @Deprecated Instant hiddenUnlockedUntil,
        @Deprecated String hiddenPinTag) {

    public static MeDto from(final User user) {
        return builder()
                .id(user.getId())
                .username(user.getUsername())
                .displayName(user.getDisplayName())
                .admin(user.isAdmin())
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UUID id;
        private String username;
        private String displayName;
        private boolean admin;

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

        public Builder displayName(final String value) {
            this.displayName = value;
            return this;
        }

        public Builder admin(final boolean value) {
            this.admin = value;
            return this;
        }

        public MeDto build() {
            return new MeDto(id, username, displayName, admin, false, true, null, null);
        }
    }
}
