package net.objecthunter.smegshots.user;

import java.util.UUID;

public record UserDto(UUID id, String username, String displayName, boolean admin) {

    public static UserDto from(final User user) {
        return new UserDto(user.getId(), user.getUsername(), user.getDisplayName(), user.isAdmin());
    }
}
