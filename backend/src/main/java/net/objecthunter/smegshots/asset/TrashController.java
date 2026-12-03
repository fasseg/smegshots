package net.objecthunter.smegshots.asset;

import net.objecthunter.smegshots.auth.AuthenticatedUser;
import net.objecthunter.smegshots.common.PageDto;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/trash")
public class TrashController {

    private final AssetService assetService;

    public TrashController(final AssetService assetService) {
        this.assetService = assetService;
    }

    @GetMapping
    public PageDto<AssetDto> list(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @RequestParam(required = false) final String cursor,
            @RequestParam(defaultValue = "200") final int limit,
            @RequestParam(defaultValue = "false") final boolean includeHidden) {
        return assetService.trash(user.id(), cursor, AssetController.clamp(limit), includeHidden);
    }

    @DeleteMapping
    public ResponseEntity<Void> empty(@AuthenticationPrincipal final AuthenticatedUser user) {
        assetService.emptyTrash(user.id());
        return ResponseEntity.noContent().build();
    }
}
