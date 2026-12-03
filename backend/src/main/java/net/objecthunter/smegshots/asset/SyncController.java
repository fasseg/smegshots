package net.objecthunter.smegshots.asset;

import net.objecthunter.smegshots.auth.AuthenticatedUser;
import net.objecthunter.smegshots.common.PageDto;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Change feed for devices that keep a local copy of the library index. */
@RestController
@RequestMapping("/api/v1/sync")
public class SyncController {

    private static final int MAX_PAGE = 2000;

    private final AssetService assetService;

    public SyncController(final AssetService assetService) {
        this.assetService = assetService;
    }

    @GetMapping("/changes")
    public PageDto<AssetDto> changes(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @RequestParam(required = false) final String cursor,
            @RequestParam(defaultValue = "500") final int limit) {
        return assetService.changes(user.id(), cursor, Math.max(1, Math.min(MAX_PAGE, limit)));
    }
}
