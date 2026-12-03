package net.objecthunter.smegshots.sharing;

import java.util.UUID;

import net.objecthunter.smegshots.user.User;

public record UserSummaryDto(UUID id, String username, String displayName) {

    public static UserSummaryDto from(final User user) {
        return new UserSummaryDto(user.getId(), user.getUsername(), user.getDisplayName());
    }
}
