package net.objecthunter.smegshots.media;

import java.util.List;

/** The tags of one metadata directory, named like it (e.g. "Exif IFD0"). */
public record MetadataGroup(String name, List<MetadataTag> tags) {

    public MetadataGroup {
        tags = List.copyOf(tags);
    }
}
