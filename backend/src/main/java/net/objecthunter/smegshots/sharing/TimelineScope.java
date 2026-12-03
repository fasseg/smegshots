package net.objecthunter.smegshots.sharing;

import java.util.Set;
import java.util.UUID;

/**
 * Whose assets a timeline query covers. The viewer's own rows follow {@code hidden}/{@code includeHidden};
 * other owners' rows follow {@link SharedVisibility}.
 */
public record TimelineScope(UUID viewer, Set<UUID> owners, boolean hidden, boolean includeHidden) {

    public TimelineScope {
        owners = Set.copyOf(owners);
    }
}
