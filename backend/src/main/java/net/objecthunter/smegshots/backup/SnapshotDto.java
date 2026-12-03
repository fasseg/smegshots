package net.objecthunter.smegshots.backup;

import java.time.Instant;
import java.util.List;

/**
 * One snapshot in the repository. {@code files} and {@code bytes} are what the snapshot holds, {@code bytesAdded} what
 * it added to the repository after deduplication and compression; null where restic did not record it.
 */
public record SnapshotDto(String id, Instant time, List<String> paths, Long files, Long bytes, Long bytesAdded) {
}
