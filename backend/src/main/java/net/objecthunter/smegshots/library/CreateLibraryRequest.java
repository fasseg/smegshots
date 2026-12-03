package net.objecthunter.smegshots.library;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateLibraryRequest(
        @NotNull UUID ownerId,
        @NotBlank @Size(max = 128) String name,
        @NotBlank @Size(max = 1024) String path) {
}
