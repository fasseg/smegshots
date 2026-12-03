package net.objecthunter.smegshots.media;

/** One metadata entry; {@code id} is the tag type, 0 for XMP properties (named by their path). */
public record MetadataTag(int id, String name, String value) {
}
