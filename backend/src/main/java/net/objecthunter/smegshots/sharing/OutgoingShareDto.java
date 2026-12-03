package net.objecthunter.smegshots.sharing;

import java.time.Instant;

/** A partner the caller shares their library with. */
public record OutgoingShareDto(UserSummaryDto partner, Instant createdAt) {
}
