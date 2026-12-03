package net.objecthunter.smegshots.media;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Camera RAW extensions and the MIME types used for them. */
public final class RawFormats {

    public static final Map<String, String> MIME_BY_EXTENSION = Map.ofEntries(
            Map.entry("nef", "image/x-nikon-nef"),
            Map.entry("nrw", "image/x-nikon-nrw"),
            Map.entry("cr2", "image/x-canon-cr2"),
            Map.entry("cr3", "image/x-canon-cr3"),
            Map.entry("crw", "image/x-canon-crw"),
            Map.entry("arw", "image/x-sony-arw"),
            Map.entry("srf", "image/x-sony-srf"),
            Map.entry("sr2", "image/x-sony-sr2"),
            Map.entry("raf", "image/x-fuji-raf"),
            Map.entry("orf", "image/x-olympus-orf"),
            Map.entry("rw2", "image/x-panasonic-rw2"),
            Map.entry("rwl", "image/x-leica-rwl"),
            Map.entry("pef", "image/x-pentax-pef"),
            Map.entry("srw", "image/x-samsung-srw"),
            Map.entry("dng", "image/x-adobe-dng"),
            Map.entry("3fr", "image/x-hasselblad-3fr"),
            Map.entry("fff", "image/x-hasselblad-fff"),
            Map.entry("iiq", "image/x-phaseone-iiq"),
            Map.entry("erf", "image/x-epson-erf"),
            Map.entry("mrw", "image/x-minolta-mrw"),
            Map.entry("mos", "image/x-leaf-mos"),
            Map.entry("kdc", "image/x-kodak-kdc"),
            Map.entry("dcr", "image/x-kodak-dcr"),
            Map.entry("x3f", "image/x-sigma-x3f"));

    private RawFormats() {
    }

    public static Optional<String> mimeTypeFor(final String fileName) {
        return extension(fileName).map(MIME_BY_EXTENSION::get);
    }

    public static boolean isRawMimeType(final String mimeType) {
        return mimeType != null && MIME_BY_EXTENSION.containsValue(mimeType.toLowerCase(Locale.ROOT));
    }

    public static boolean isRaw(final Path file) {
        return mimeTypeFor(file.getFileName().toString()).isPresent();
    }

    private static Optional<String> extension(final String fileName) {
        final int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return Optional.empty();
        }
        return Optional.of(fileName.substring(dot + 1).toLowerCase(Locale.ROOT));
    }
}
