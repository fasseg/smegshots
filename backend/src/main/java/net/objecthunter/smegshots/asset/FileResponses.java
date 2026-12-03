package net.objecthunter.smegshots.asset;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import net.objecthunter.smegshots.media.MediaKind;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * File responses. Immutable files and requests carrying {@code ?v=} are cached for a year; versioned files without
 * it revalidate via ETag (Spring answers a matching If-None-Match with 304).
 *
 * <p>The bytes come from users, so a file must never act as a page of this site: known photo and video formats are
 * shown inline, everything else is a download, a type that could be a document goes out as plain bytes, and every
 * response forbids scripts in case a browser opens it as a page anyway.
 */
public final class FileResponses {

    private static final CacheControl FOREVER = CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable();

    /** No scripts and nothing loaded from elsewhere; what the browser's own image and video viewers need stays allowed. */
    private static final String NO_SCRIPTS =
            "default-src 'none'; img-src 'self' data:; media-src 'self'; style-src 'unsafe-inline'; form-action 'none'; base-uri 'none'";

    /** On top of that the page gets no origin of its own, so it could not use the session even if a script ran. */
    public static final String CONTENT_SECURITY_POLICY = "sandbox; " + NO_SCRIPTS;

    /**
     * Videos go without the sandbox: Chrome's video viewer fetches the file a second time from inside the page, which
     * a page without an origin is not allowed to do, so a video opened in a tab would stay black.
     */
    public static final String VIDEO_CONTENT_SECURITY_POLICY = NO_SCRIPTS;

    private FileResponses() {
    }

    public static ResponseEntity<Resource> file(final StoredFile stored, final String version) {
        final String mimeType = stored.mimeType();
        final ContentDisposition disposition = (MediaKind.isBrowserSafe(mimeType) ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(stored.fileName(), StandardCharsets.UTF_8)
                .build();
        final ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(MediaKind.isPlainMedia(mimeType) ? MediaType.parseMediaType(mimeType) : MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("Content-Security-Policy", playsInBrowser(mimeType) ? VIDEO_CONTENT_SECURITY_POLICY : CONTENT_SECURITY_POLICY);
        if (stored.etag() == null || version != null) {
            builder.cacheControl(FOREVER);
        } else {
            builder.cacheControl(CacheControl.noCache().cachePrivate()).eTag(stored.etag());
        }
        return builder.body(new FileSystemResource(stored.path()));
    }

    private static boolean playsInBrowser(final String mimeType) {
        return MediaKind.isBrowserSafe(mimeType) && MediaKind.fromMimeType(mimeType).orElse(null) == MediaKind.VIDEO;
    }
}
