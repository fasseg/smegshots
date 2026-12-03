package net.objecthunter.smegshots.sharing;

import jakarta.validation.constraints.NotNull;

public record IncomingShareRequest(@NotNull Boolean showInTimeline) {
}
