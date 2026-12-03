package net.objecthunter.smegshots.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateUserRequest(
        @NotBlank @Size(max = 64) @Pattern(regexp = "[a-zA-Z0-9._-]+") String username,
        @NotBlank @Size(max = 128) String displayName,
        boolean admin) {
}
