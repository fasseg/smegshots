package net.objecthunter.smegshots.common;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

public record IdsRequest(@NotEmpty @Size(max = 1000) List<UUID> ids) {
}
