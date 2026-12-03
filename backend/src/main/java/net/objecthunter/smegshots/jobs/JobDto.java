package net.objecthunter.smegshots.jobs;

import java.time.Instant;
import java.util.UUID;

/**
 * One background job as the admin page shows it. {@code scheduledFor} is set for a job that waits for a point in time,
 * null for one that waits for its worker; {@code done} and {@code total} are null while unknown; {@code message} is
 * the result summary or the error.
 */
public record JobDto(
        UUID id,
        JobKind kind,
        String title,
        JobState state,
        Instant createdAt,
        Instant scheduledFor,
        Instant startedAt,
        Instant finishedAt,
        Integer done,
        Integer total,
        String message) {
}
