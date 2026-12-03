package net.objecthunter.smegshots.asset;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;

import net.objecthunter.smegshots.auth.AuthenticatedUser;
import net.objecthunter.smegshots.common.IdsRequest;
import net.objecthunter.smegshots.common.PageDto;
import net.objecthunter.smegshots.media.FullMetadata;
import net.objecthunter.smegshots.media.FullMetadataReader;
import net.objecthunter.smegshots.sharing.AccessPolicy;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/assets")
public class AssetController {

    private static final int DEFAULT_PAGE = 200;
    private static final int MAX_PAGE = 1000;

    /** Original bytes never change, so neither does their metadata. */
    private static final String METADATA_CACHE = "private, max-age=86400";

    private final AssetService assetService;
    private final AccessPolicy accessPolicy;
    private final FullMetadataReader metadataReader;

    public AssetController(final AssetService assetService, final AccessPolicy accessPolicy, final FullMetadataReader metadataReader) {
        this.assetService = assetService;
        this.accessPolicy = accessPolicy;
        this.metadataReader = metadataReader;
    }

    @GetMapping
    public PageDto<AssetDto> timeline(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @RequestParam(required = false) final String cursor,
            @RequestParam(defaultValue = "" + DEFAULT_PAGE) final int limit,
            @RequestParam(defaultValue = "false") final boolean hidden,
            @RequestParam(defaultValue = "false") final boolean includeHidden,
            @RequestParam(required = false) final String rating,
            @RequestParam(required = false) final String kind,
            @RequestParam(required = false) final String origin,
            @RequestParam(required = false) final String newerThan,
            @RequestParam(required = false) final java.time.LocalDate day) {
        return assetService.timeline(accessPolicy.timelineScope(user.id(), hidden, includeHidden), cursor, newerThan, day,
                clamp(limit), RatingFilter.parse(rating), MediaKindFilter.parse(kind), OriginFilter.parse(origin));
    }

    @GetMapping("/days")
    public List<DayCount> days(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @RequestParam(defaultValue = "false") final boolean hidden,
            @RequestParam(defaultValue = "false") final boolean includeHidden,
            @RequestParam(required = false) final String rating,
            @RequestParam(required = false) final String kind,
            @RequestParam(required = false) final String origin) {
        return assetService.timelineDays(accessPolicy.timelineScope(user.id(), hidden, includeHidden),
                RatingFilter.parse(rating), MediaKindFilter.parse(kind), OriginFilter.parse(origin));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AssetDto> upload(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @Valid @RequestPart("metadata") final UploadMetadata metadata,
            @RequestPart("file") final MultipartFile file) throws IOException {
        final UploadResult result;
        try (InputStream content = file.getInputStream()) {
            result = assetService.upload(user.id(), metadata, content);
        }
        return uploadResponse(result);
    }

    /** 201 created, 200 duplicate, 410 tombstone. */
    static ResponseEntity<AssetDto> uploadResponse(final UploadResult result) {
        final HttpStatus status = switch (result.outcome()) {
            case CREATED -> HttpStatus.CREATED;
            case DUPLICATE -> HttpStatus.OK;
            case TOMBSTONED -> HttpStatus.GONE;
        };
        return ResponseEntity.status(status).body(AssetDto.from(result.asset()));
    }

    @PostMapping("/check")
    public CheckResponse check(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @Valid @RequestBody final CheckRequest request) {
        return assetService.check(user.id(), request.checksums());
    }

    @GetMapping("/{id}")
    public AssetDto get(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id) {
        return assetService.describe(user.id(), id);
    }

    @GetMapping("/{id}/original")
    public ResponseEntity<Resource> original(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id) {
        return FileResponses.file(assetService.original(user.id(), id), null);
    }

    /** All metadata of the original file (also for edited assets); unreadable files yield empty groups and an error. */
    @GetMapping("/{id}/metadata")
    public ResponseEntity<AssetMetadataDto> metadata(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id) {
        final StoredFile original = assetService.original(user.id(), id);
        final FullMetadata metadata = metadataReader.read(original.path());
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, METADATA_CACHE)
                .body(new AssetMetadataDto(id, original.fileName(), metadata.groups(), metadata.errors()));
    }

    @GetMapping("/{id}/preview")
    public ResponseEntity<Resource> preview(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @RequestParam(name = "v", required = false) final String version) {
        return FileResponses.file(assetService.preview(user.id(), id), version);
    }

    @GetMapping("/{id}/tv")
    public ResponseEntity<Resource> tvImage(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @RequestParam(name = "v", required = false) final String version) throws IOException {
        return FileResponses.file(assetService.tvImage(user.id(), id), version);
    }

    @GetMapping("/{id}/thumbnail")
    public ResponseEntity<Resource> thumbnail(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @RequestParam(name = "v", required = false) final String version) {
        return FileResponses.file(assetService.thumbnail(user.id(), id), version);
    }

    @PostMapping("/trash")
    public List<AssetDto> trash(@AuthenticationPrincipal final AuthenticatedUser user, @Valid @RequestBody final IdsRequest request) {
        return assetService.trash(user.id(), request.ids());
    }

    @PostMapping("/restore")
    public List<AssetDto> restore(@AuthenticationPrincipal final AuthenticatedUser user, @Valid @RequestBody final IdsRequest request) {
        return assetService.restore(user.id(), request.ids());
    }

    @PostMapping("/rating")
    public List<AssetDto> rate(@AuthenticationPrincipal final AuthenticatedUser user, @Valid @RequestBody final RatingRequest request) {
        return assetService.setRating(user.id(), request.ids(), request.rating());
    }

    @PostMapping("/hide")
    public List<AssetDto> hide(@AuthenticationPrincipal final AuthenticatedUser user, @Valid @RequestBody final IdsRequest request) {
        return assetService.setHidden(user.id(), request.ids(), true);
    }

    @PostMapping("/unhide")
    public List<AssetDto> unhide(@AuthenticationPrincipal final AuthenticatedUser user, @Valid @RequestBody final IdsRequest request) {
        return assetService.setHidden(user.id(), request.ids(), false);
    }

    @PostMapping("/delete")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal final AuthenticatedUser user, @Valid @RequestBody final IdsRequest request) {
        assetService.purge(user.id(), request.ids());
        return ResponseEntity.noContent().build();
    }

    public static int clamp(final int limit) {
        return Math.max(1, Math.min(MAX_PAGE, limit));
    }
}
