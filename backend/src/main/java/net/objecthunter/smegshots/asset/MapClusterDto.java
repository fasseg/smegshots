package net.objecthunter.smegshots.asset;

import java.util.UUID;

/**
 * The items of one grid cell of the map: how many, their average position, the box around them and the newest one that
 * has a thumbnail ({@code coverId} is null when none has).
 */
public record MapClusterDto(
        long count,
        double latitude,
        double longitude,
        double west,
        double south,
        double east,
        double north,
        UUID coverId,
        Integer coverVersion) {
}
