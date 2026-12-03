package net.objecthunter.smegshots.common;

import java.time.Instant;
import java.util.UUID;

import net.objecthunter.smegshots.error.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CursorTest {

    @Test
    void roundTripsWithMicrosecondPrecision() {
        final Cursor cursor = new Cursor(Instant.parse("2026-10-19T12:34:56.123456Z"), UUID.randomUUID());
        assertThat(Cursor.decode(cursor.encode())).isEqualTo(cursor);
    }

    @Test
    void rejectsGarbage() {
        assertThatThrownBy(() -> Cursor.decode("not-a-cursor")).isInstanceOf(BadRequestException.class);
    }
}
