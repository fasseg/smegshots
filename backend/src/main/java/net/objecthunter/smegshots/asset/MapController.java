package net.objecthunter.smegshots.asset;

import java.util.List;

import net.objecthunter.smegshots.auth.AuthenticatedUser;
import net.objecthunter.smegshots.common.PageDto;
import net.objecthunter.smegshots.error.BadRequestException;
import net.objecthunter.smegshots.sharing.AccessPolicy;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Where the items of the timeline were taken: grouped for a map, and listed for one place. */
@RestController
@RequestMapping("/api/v1/assets/map")
public class MapController {

    private static final int DEFAULT_PAGE = 200;
    /** Smaller cells than about a centimetre tell nothing apart and only invite huge answers. */
    private static final double MIN_CELL = 1e-7;

    private final AssetService assetService;
    private final AccessPolicy accessPolicy;

    public MapController(final AssetService assetService, final AccessPolicy accessPolicy) {
        this.assetService = assetService;
        this.accessPolicy = accessPolicy;
    }

    @GetMapping
    public List<MapClusterDto> clusters(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @RequestParam final double cellLon,
            @RequestParam final double cellLat,
            @RequestParam(required = false) final Double west,
            @RequestParam(required = false) final Double south,
            @RequestParam(required = false) final Double east,
            @RequestParam(required = false) final Double north,
            @RequestParam(defaultValue = "false") final boolean includeHidden) {
        if (!(cellLon >= MIN_CELL && cellLon <= 360.0) || !(cellLat >= MIN_CELL && cellLat <= 180.0)) {
            throw new BadRequestException("cellLon must be between 1e-7 and 360, cellLat between 1e-7 and 180");
        }
        return assetService.mapClusters(accessPolicy.timelineScope(user.id(), false, includeHidden), cellLon, cellLat,
                GeoBox.of(west, south, east, north));
    }

    @GetMapping("/items")
    public PageDto<AssetDto> items(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @RequestParam(required = false) final Double west,
            @RequestParam(required = false) final Double south,
            @RequestParam(required = false) final Double east,
            @RequestParam(required = false) final Double north,
            @RequestParam(required = false) final String cursor,
            @RequestParam(defaultValue = "" + DEFAULT_PAGE) final int limit,
            @RequestParam(defaultValue = "false") final boolean includeHidden) {
        return assetService.mapItems(accessPolicy.timelineScope(user.id(), false, includeHidden),
                GeoBox.of(west, south, east, north), cursor, AssetController.clamp(limit));
    }
}
