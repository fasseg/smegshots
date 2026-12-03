package net.objecthunter.smegshots.asset;

import net.objecthunter.smegshots.error.BadRequestException;

/** Rating filter from the `rating` query parameter: "1" to "5" = at least that many stars, "unrated" = none yet. */
public record RatingFilter(int minRating, boolean unratedOnly) {

    public static final RatingFilter ANY = new RatingFilter(0, false);

    public static RatingFilter parse(final String value) {
        if (value == null || value.isBlank()) {
            return ANY;
        }
        return switch (value.strip()) {
            case "1", "2", "3", "4", "5" -> new RatingFilter(Integer.parseInt(value.strip()), false);
            case "unrated" -> new RatingFilter(0, true);
            default -> throw new BadRequestException("rating must be 1 to 5 or unrated");
        };
    }
}
