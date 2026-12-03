package net.objecthunter.smegshots.common;

import java.util.List;

/**
 * One page of results; {@code nextCursor} continues towards older items and is null on the last page.
 * Change feeds differ: there it is null only on an empty page.
 * {@code prevCursor} continues towards newer items when a list was opened in the middle (e.g. a timeline jump).
 */
public record PageDto<T>(List<T> items, String nextCursor, String prevCursor) {

    public PageDto(final List<T> items, final String nextCursor) {
        this(items, nextCursor, null);
    }
}
