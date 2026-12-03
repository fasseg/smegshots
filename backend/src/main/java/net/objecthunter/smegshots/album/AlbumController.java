package net.objecthunter.smegshots.album;

import java.util.List;
import java.util.UUID;

import net.objecthunter.smegshots.asset.AssetDto;
import net.objecthunter.smegshots.auth.AuthenticatedUser;
import net.objecthunter.smegshots.common.IdsRequest;
import net.objecthunter.smegshots.common.PageDto;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AlbumController {

    private static final int MAX_PAGE = 1000;

    private final AlbumService albumService;

    public AlbumController(final AlbumService albumService) {
        this.albumService = albumService;
    }

    @GetMapping("/albums")
    public List<AlbumDto> list(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @RequestParam(defaultValue = "false") final boolean hidden,
            @RequestParam(defaultValue = "false") final boolean includeHidden) {
        return albumService.list(user.id(), hidden, includeHidden);
    }

    @PostMapping("/albums")
    @ResponseStatus(HttpStatus.CREATED)
    public AlbumDto create(@AuthenticationPrincipal final AuthenticatedUser user, @Valid @RequestBody final AlbumRequest request) {
        return albumService.create(user.id(), request);
    }

    @GetMapping("/albums/{id}")
    public AlbumDto get(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @RequestParam(defaultValue = "false") final boolean includeHidden) {
        return albumService.get(user.id(), id, includeHidden);
    }

    @PutMapping("/albums/{id}")
    public AlbumDto update(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @Valid @RequestBody final AlbumRequest request) {
        return albumService.update(user.id(), id, request);
    }

    @DeleteMapping("/albums/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id) {
        albumService.delete(user.id(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/albums/{id}/assets")
    public PageDto<AssetDto> assets(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @RequestParam(required = false) final String cursor,
            @RequestParam(defaultValue = "200") final int limit,
            @RequestParam(required = false) final String rating,
            @RequestParam(required = false) final String kind,
            @RequestParam(defaultValue = "false") final boolean includeHidden) {
        return albumService.assets(user.id(), id, cursor, Math.max(1, Math.min(MAX_PAGE, limit)),
                net.objecthunter.smegshots.asset.RatingFilter.parse(rating), net.objecthunter.smegshots.asset.MediaKindFilter.parse(kind),
                includeHidden);
    }

    @GetMapping("/albums/{id}/asset-ids")
    public List<UUID> assetIds(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @RequestParam(required = false) final String rating,
            @RequestParam(required = false) final String kind,
            @RequestParam(defaultValue = "false") final boolean includeHidden) {
        return albumService.assetIds(user.id(), id, net.objecthunter.smegshots.asset.RatingFilter.parse(rating),
                net.objecthunter.smegshots.asset.MediaKindFilter.parse(kind), includeHidden);
    }

    @PostMapping("/albums/{id}/assets")
    public AlbumDto addAssets(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @Valid @RequestBody final IdsRequest request) {
        return albumService.addAssets(user.id(), id, request.ids());
    }

    @PostMapping("/albums/{id}/assets/remove")
    public AlbumDto removeAssets(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @Valid @RequestBody final IdsRequest request) {
        return albumService.removeAssets(user.id(), id, request.ids());
    }

    @PostMapping("/albums/{id}/hide")
    public AlbumDto hide(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id) {
        return albumService.setHidden(user.id(), id, true);
    }

    @PostMapping("/albums/{id}/unhide")
    public AlbumDto unhide(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id) {
        return albumService.setHidden(user.id(), id, false);
    }

    @GetMapping("/assets/{id}/albums")
    public List<AlbumDto> albumsOfAsset(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @RequestParam(defaultValue = "false") final boolean includeHidden) {
        return albumService.albumsOf(user.id(), id, includeHidden);
    }
}
