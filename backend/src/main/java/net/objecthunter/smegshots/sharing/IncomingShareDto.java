package net.objecthunter.smegshots.sharing;

import java.time.Instant;

/** An owner who shares their library with the caller. */
public record IncomingShareDto(UserSummaryDto owner, boolean showInTimeline, Instant createdAt) {
}
