package net.objecthunter.smegshots.sharing;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import net.objecthunter.smegshots.album.AlbumDto;
import net.objecthunter.smegshots.album.AlbumService;
import net.objecthunter.smegshots.asset.AssetController;
import net.objecthunter.smegshots.asset.AssetDto;
import net.objecthunter.smegshots.asset.AssetService;
import net.objecthunter.smegshots.asset.DayCount;
import net.objecthunter.smegshots.asset.MediaKindFilter;
import net.objecthunter.smegshots.asset.OriginFilter;
import net.objecthunter.smegshots.asset.RatingFilter;
import net.objecthunter.smegshots.auth.AuthenticatedUser;
import net.objecthunter.smegshots.common.PageDto;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only views of one owner's library for a partner; 404 unless the owner shares with the caller. */
@RestController
@RequestMapping("/api/v1/shared/{ownerId}")
public class SharedContentController {

    private static final int MAX_CHANGES_PAGE = 2000;

    private final AccessPolicy accessPolicy;
    private final AssetService assetService;
    private final AlbumService albumService;
    private final SharingService sharingService;

    public SharedContentController(
            final AccessPolicy accessPolicy,
            final AssetService assetService,
            final AlbumService albumService,
            final SharingService sharingService) {
        this.accessPolicy = accessPolicy;
        this.assetService = assetService;
        this.albumService = albumService;
        this.sharingService = sharingService;
    }

    @GetMapping("/assets")
    public PageDto<AssetDto> assets(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID ownerId,
            @RequestParam(required = false) final String cursor,
            @RequestParam(defaultValue = "200") final int limit,
            @RequestParam(required = false) final String rating,
            @RequestParam(required = false) final String kind,
            @RequestParam(required = false) final String newerThan,
            @RequestParam(required = false) final LocalDate day) {
        return assetService.timeline(accessPolicy.partnerScope(user.id(), ownerId), cursor, newerThan, day,
                AssetController.clamp(limit), RatingFilter.parse(rating), MediaKindFilter.parse(kind), OriginFilter.ANY);
    }

    @GetMapping("/assets/days")
    public List<DayCount> days(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID ownerId,
            @RequestParam(required = false) final String rating,
            @RequestParam(required = false) final String kind) {
        return assetService.timelineDays(accessPolicy.partnerScope(user.id(), ownerId), RatingFilter.parse(rating),
                MediaKindFilter.parse(kind), OriginFilter.ANY);
    }

    @GetMapping("/albums")
    public List<AlbumDto> albums(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID ownerId) {
        return albumService.listShared(user.id(), ownerId);
    }

    @GetMapping("/changes")
    public PageDto<PartnerChangeDto> changes(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID ownerId,
            @RequestParam(required = false) final String cursor,
            @RequestParam(defaultValue = "500") final int limit) {
        return sharingService.partnerChanges(user.id(), ownerId, cursor, Math.max(1, Math.min(MAX_CHANGES_PAGE, limit)));
    }
}
