package net.objecthunter.smegshots.asset;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

import net.objecthunter.smegshots.auth.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Resumable chunked uploads for large files; {@code POST /assets} stays for small ones. */
@RestController
@RequestMapping("/api/v1/assets/uploads")
public class UploadSessionController {

    /** Set on asset responses so clients can tell them from session responses. */
    public static final String UPLOAD_COMPLETE_HEADER = "X-Upload-Complete";

    private final UploadSessionService uploadSessionService;

    public UploadSessionController(final UploadSessionService uploadSessionService) {
        this.uploadSessionService = uploadSessionService;
    }

    @PostMapping
    public ResponseEntity<?> create(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @Valid @RequestBody final UploadSessionRequest request) throws IOException {
        return switch (uploadSessionService.open(user.id(), request)) {
            case UploadSessionService.Opened opened ->
                    ResponseEntity.status(opened.created() ? HttpStatus.CREATED : HttpStatus.OK).body(opened.session());
            case UploadSessionService.AlreadyStored stored -> assetResponse(stored.result());
        };
    }

    @GetMapping("/{id}")
    public UploadSessionDto get(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id) throws IOException {
        return uploadSessionService.get(user.id(), id);
    }

    @PutMapping("/{id}")
    public UploadSessionDto append(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @RequestParam final long offset,
            final HttpServletRequest request) throws IOException {
        try (InputStream body = request.getInputStream()) {
            return uploadSessionService.append(user.id(), id, offset, request.getContentLengthLong(), body);
        }
    }

    @PostMapping("/{id}/complete")
    public ResponseEntity<AssetDto> complete(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id)
            throws IOException {
        return assetResponse(uploadSessionService.complete(user.id(), id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id) {
        uploadSessionService.delete(user.id(), id);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(UploadSessionConflictException.class)
    public ResponseEntity<UploadSessionDto> handleConflict(final UploadSessionConflictException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(e.session());
    }

    private static ResponseEntity<AssetDto> assetResponse(final UploadResult result) {
        final ResponseEntity<AssetDto> response = AssetController.uploadResponse(result);
        return ResponseEntity.status(response.getStatusCode()).header(UPLOAD_COMPLETE_HEADER, "true").body(response.getBody());
    }
}
