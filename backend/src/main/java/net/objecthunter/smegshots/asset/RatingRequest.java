package net.objecthunter.smegshots.asset;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/** {@code rating} 0 clears the rating, 1 to 5 are stars. */
public record RatingRequest(@NotEmpty @Size(max = 1000) List<UUID> ids, @Min(0) @Max(5) int rating) {
}
