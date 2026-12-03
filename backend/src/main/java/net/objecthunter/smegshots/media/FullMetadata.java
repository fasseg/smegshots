package net.objecthunter.smegshots.media;

import java.util.List;

/** All metadata groups of a file in file order, plus the reader's error messages. */
public record FullMetadata(List<MetadataGroup> groups, List<String> errors) {

    public FullMetadata {
        groups = List.copyOf(groups);
        errors = List.copyOf(errors);
    }
}
