package net.objecthunter.smegshots.asset;

import net.objecthunter.smegshots.error.BadRequestException;

/**
 * A box of coordinates in degrees, edges included. {@code west} greater than {@code east} means it crosses the
 * antimeridian.
 */
public record GeoBox(double west, double south, double east, double north) {

    public static final GeoBox WORLD = new GeoBox(-180.0, -90.0, 180.0, 90.0);

    /** From query parameters: none of them is the whole world, otherwise all four are needed. */
    public static GeoBox of(final Double west, final Double south, final Double east, final Double north) {
        if (west == null && south == null && east == null && north == null) {
            return WORLD;
        }
        if (west == null || south == null || east == null || north == null) {
            throw new BadRequestException("west, south, east and north belong together");
        }
        if (!(Math.abs(west) <= 180.0) || !(Math.abs(east) <= 180.0)) {
            throw new BadRequestException("west and east must be between -180 and 180");
        }
        if (!(Math.abs(south) <= 90.0) || !(Math.abs(north) <= 90.0) || south > north) {
            throw new BadRequestException("south and north must be between -90 and 90, south not above north");
        }
        return new GeoBox(west, south, east, north);
    }

    public boolean wraps() {
        return west > east;
    }
}
