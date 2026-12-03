package net.objecthunter.smegshots.asset;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

public record CheckRequest(@NotEmpty @Size(max = 1000) List<String> checksums) {
}
