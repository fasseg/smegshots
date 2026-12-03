package net.objecthunter.smegshots.media;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.StringValue;
import com.drew.metadata.Tag;
import com.drew.metadata.file.FileSystemDirectory;
import com.drew.metadata.xmp.XmpDirectory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Every metadata directory metadata-extractor reads from a file, minus anything revealing the server's file system. */
@Component
public class FullMetadataReader {

    static final int MAX_VALUE_LENGTH = 2000;
    /** Byte arrays described longer than this are shown as their size. */
    private static final int MAX_BYTES_DESCRIPTION = 256;
    /** Binary-looking text longer than this is shown as its size. */
    private static final int MAX_BINARY_TEXT = 64;
    private static final Pattern VALUES = Pattern.compile("\\[(\\d+) values?]");
    private static final Logger log = LoggerFactory.getLogger(FullMetadataReader.class);

    public FullMetadata read(final Path file) {
        final Path parent = file.toAbsolutePath().getParent();
        final String serverDir = parent == null ? null : parent.toString();
        final Metadata metadata;
        try {
            metadata = ImageMetadataReader.readMetadata(file.toFile());
        } catch (final ImageProcessingException e) {
            return failed(scrub(Objects.requireNonNullElse(e.getMessage(), "Unsupported file format"), serverDir));
        } catch (final IOException e) {
            return failed("Could not read the file");
        } catch (final RuntimeException e) {
            log.warn("Metadata of {} unreadable: {}", file.getFileName(), e.toString());
            return failed("Could not read the metadata");
        }
        final List<MetadataGroup> groups = new ArrayList<>();
        final List<String> errors = new ArrayList<>();
        for (final Directory directory : metadata.getDirectories()) {
            if (directory instanceof FileSystemDirectory) {
                continue;
            }
            for (final String error : directory.getErrors()) {
                errors.add(scrub(error, serverDir));
            }
            final List<MetadataTag> tags = tags(directory, serverDir);
            if (!tags.isEmpty()) {
                groups.add(new MetadataGroup(directory.getName(), tags));
            }
        }
        return new FullMetadata(groups, errors);
    }

    private static FullMetadata failed(final String error) {
        return new FullMetadata(List.of(), List.of(error));
    }

    private static List<MetadataTag> tags(final Directory directory, final String serverDir) {
        final List<MetadataTag> tags = new ArrayList<>();
        for (final Tag tag : directory.getTags()) {
            final String value = value(directory, tag.getTagType());
            if (value != null && !leaks(value, serverDir)) {
                tags.add(new MetadataTag(tag.getTagType(), tag.getTagName(), value));
            }
        }
        if (directory instanceof final XmpDirectory xmp) {
            final Map<String, String> properties = new TreeMap<>(xmp.getXmpProperties());
            for (final Map.Entry<String, String> property : properties.entrySet()) {
                final String value = property.getValue() == null ? null : text(property.getValue(), property.getValue().length());
                if (value != null && !leaks(value, serverDir)) {
                    tags.add(new MetadataTag(0, property.getKey(), value));
                }
            }
        }
        return tags;
    }

    /** Human readable value: the description, else the raw string; binary content as "[N bytes]". */
    static String value(final Directory directory, final int tagType) {
        final Object raw = directory.getObject(tagType);
        final String description = describe(directory, tagType);
        if (raw instanceof final byte[] bytes) {
            final boolean listed = description != null && VALUES.matcher(description).matches();
            if (description == null || listed || description.length() > MAX_BYTES_DESCRIPTION || binary(description)) {
                return bytes(bytes.length);
            }
        }
        if (description == null) {
            return null;
        }
        final int size = raw instanceof final StringValue string ? string.getBytes().length : description.getBytes(StandardCharsets.UTF_8).length;
        return text(description, size);
    }

    private static String describe(final Directory directory, final int tagType) {
        try {
            final String description = directory.getDescription(tagType);
            return description != null ? description : directory.getString(tagType);
        } catch (final RuntimeException e) {
            // Malformed values can trip a descriptor.
            return directory.getString(tagType);
        }
    }

    /** Trims trailing padding, collapses binary-looking text to its size and caps the length. */
    static String text(final String value, final int size) {
        final String trimmed = value.replaceFirst("[\\x00\\s]+$", "");
        if (trimmed.length() > MAX_BINARY_TEXT && binary(trimmed)) {
            return bytes(size);
        }
        return trimmed.length() > MAX_VALUE_LENGTH ? trimmed.substring(0, MAX_VALUE_LENGTH - 1) + "…" : trimmed;
    }

    /** More than a tenth control or replacement characters. */
    private static boolean binary(final String value) {
        final long odd = value.chars()
                .filter(c -> c == '�' || (Character.isISOControl(c) && c != '\t' && c != '\n' && c != '\r'))
                .count();
        return odd * 10 > value.length();
    }

    private static String bytes(final int count) {
        return "[" + count + " bytes]";
    }

    private static boolean leaks(final String value, final String serverDir) {
        return serverDir != null && value.contains(serverDir);
    }

    private static String scrub(final String message, final String serverDir) {
        return serverDir == null ? message : message.replace(serverDir + File.separator, "").replace(serverDir, "");
    }
}
