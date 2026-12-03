package net.objecthunter.smegshots.asset;

import java.util.List;
import java.util.UUID;

/** Which of the requested checksums the server already knows, in any status. */
public record CheckResponse(List<Match> matches) {

    public record Match(String checksum, UUID assetId, AssetStatus status) {
    }
}
