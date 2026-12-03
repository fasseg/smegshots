package net.objecthunter.smegshots.media;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public enum MediaKind {
    PHOTO,
    VIDEO;

    private static final Map<String, String> EXTENSIONS = Map.ofEntries(
            Map.entry("image/jpeg", "jpg"),
            Map.entry("image/png", "png"),
            Map.entry("image/webp", "webp"),
            Map.entry("image/gif", "gif"),
            Map.entry("image/heic", "heic"),
            Map.entry("image/heif", "heif"),
            Map.entry("image/avif", "avif"),
            Map.entry("image/x-adobe-dng", "dng"),
            Map.entry("video/mp4", "mp4"),
            Map.entry("video/quicktime", "mov"),
            Map.entry("video/3gpp", "3gp"),
            Map.entry("video/x-matroska", "mkv"),
            Map.entry("video/webm", "webm"));

    private static final Map<String, String> MIME_BY_EXTENSION = Map.ofEntries(
            Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"),
            Map.entry("png", "image/png"),
            Map.entry("webp", "image/webp"),
            Map.entry("gif", "image/gif"),
            Map.entry("heic", "image/heic"),
            Map.entry("heif", "image/heif"),
            Map.entry("avif", "image/avif"),
            Map.entry("dng", "image/x-adobe-dng"),
            Map.entry("mp4", "video/mp4"),
            Map.entry("m4v", "video/mp4"),
            Map.entry("mov", "video/quicktime"),
            Map.entry("3gp", "video/3gpp"),
            Map.entry("mkv", "video/x-matroska"),
            Map.entry("webm", "video/webm"),
            Map.entry("avi", "video/x-msvideo"),
            Map.entry("mts", "video/mp2t"),
            Map.entry("m2ts", "video/mp2t"));

    /** A bare image or video type: no parameters, nothing a header could be bent with. */
    private static final Pattern PLAIN_MEDIA_TYPE = Pattern.compile("(image|video)/[a-z0-9][a-z0-9.+-]*");

    /** Photo and video formats a browser shows as pixels or frames, so opening one in a tab is harmless. */
    private static final Set<String> BROWSER_SAFE = Stream.concat(EXTENSIONS.keySet().stream(), MIME_BY_EXTENSION.values().stream())
            .collect(Collectors.toUnmodifiableSet());

    /**
     * True for an image or video type that holds only pixels or frames. Image types that are documents (SVG and
     * anything else built on XML or HTML) are not: a browser runs the scripts inside them.
     */
    public static boolean isPlainMedia(final String mimeType) {
        if (mimeType == null) {
            return false;
        }
        final String normalized = mimeType.toLowerCase(Locale.ROOT);
        return PLAIN_MEDIA_TYPE.matcher(normalized).matches()
                && !normalized.contains("svg") && !normalized.contains("xml") && !normalized.contains("html");
    }

    /** True for the known photo and video formats that may be shown in the browser instead of downloaded. */
    public static boolean isBrowserSafe(final String mimeType) {
        return mimeType != null && BROWSER_SAFE.contains(mimeType.toLowerCase(Locale.ROOT));
    }

    /** MIME type guessed from a file name, for files found on disk rather than uploaded. */
    public static Optional<String> mimeTypeForFile(final String fileName) {
        final Optional<String> raw = RawFormats.mimeTypeFor(fileName);
        if (raw.isPresent()) {
            return raw;
        }
        final int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return Optional.empty();
        }
        return Optional.ofNullable(MIME_BY_EXTENSION.get(fileName.substring(dot + 1).toLowerCase(Locale.ROOT)));
    }

    public static Optional<MediaKind> fromMimeType(final String mimeType) {
        if (mimeType == null) {
            return Optional.empty();
        }
        final String normalized = mimeType.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("image/")) {
            return Optional.of(PHOTO);
        }
        if (normalized.startsWith("video/")) {
            return Optional.of(VIDEO);
        }
        return Optional.empty();
    }

    /** File extension for stored originals: taken from the file name when sane, else from the MIME type. */
    public static String extensionFor(final String fileName, final String mimeType) {
        if (fileName != null) {
            final int dot = fileName.lastIndexOf('.');
            if (dot > 0 && dot < fileName.length() - 1) {
                final String extension = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
                if (extension.length() <= 5 && extension.chars().allMatch(Character::isLetterOrDigit)) {
                    return extension;
                }
            }
        }
        return EXTENSIONS.getOrDefault(mimeType == null ? "" : mimeType.toLowerCase(Locale.ROOT), "bin");
    }
}
