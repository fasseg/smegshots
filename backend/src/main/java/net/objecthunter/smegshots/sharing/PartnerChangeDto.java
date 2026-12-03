package net.objecthunter.smegshots.sharing;

import java.util.UUID;

import net.objecthunter.smegshots.asset.AssetDto;

/** One row of the partner feed; {@code removed} items carry no asset and must be dropped by the client. */
public record PartnerChangeDto(UUID id, boolean removed, AssetDto asset) {
}
