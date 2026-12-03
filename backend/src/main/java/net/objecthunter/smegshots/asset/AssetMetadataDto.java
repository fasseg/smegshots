package net.objecthunter.smegshots.asset;

import java.util.List;
import java.util.UUID;

import net.objecthunter.smegshots.media.MetadataGroup;

/** Everything metadata-extractor finds in an asset's original file. */
public record AssetMetadataDto(UUID assetId, String fileName, List<MetadataGroup> groups, List<String> errors) {

    public AssetMetadataDto {
        groups = List.copyOf(groups);
        errors = List.copyOf(errors);
    }
}
