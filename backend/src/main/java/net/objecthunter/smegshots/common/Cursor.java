package net.objecthunter.smegshots.common;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import net.objecthunter.smegshots.error.BadRequestException;

/** Opaque keyset-pagination cursor: a timestamp plus the id that breaks ties. */
public record Cursor(Instant timestamp, UUID id) {

    public String encode() {
        final String raw = Timestamps.toEpochMicros(timestamp) + ":" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static Cursor decode(final String encoded) {
        try {
            final String raw = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            final int separator = raw.indexOf(':');
            final long micros = Long.parseLong(raw.substring(0, separator));
            final UUID id = UUID.fromString(raw.substring(separator + 1));
            return new Cursor(Timestamps.fromEpochMicros(micros), id);
        } catch (final RuntimeException e) {
            throw new BadRequestException("Invalid cursor");
        }
    }
}
