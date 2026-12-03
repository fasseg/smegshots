package net.objecthunter.smegshots.sharing;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import net.objecthunter.smegshots.album.Album;
import net.objecthunter.smegshots.album.AlbumRepository;
import net.objecthunter.smegshots.asset.Asset;
import net.objecthunter.smegshots.asset.AssetRepository;
import net.objecthunter.smegshots.asset.AssetStatus;
import net.objecthunter.smegshots.error.NotFoundException;
import net.objecthunter.smegshots.user.User;
import net.objecthunter.smegshots.user.UserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Single place deciding what a viewer may read: their own content, or what a partner shares with them. */
@Component
public class AccessPolicy {

    private final AssetRepository assets;
    private final AlbumRepository albums;
    private final PartnerShareRepository shares;
    private final UserRepository users;

    public AccessPolicy(
            final AssetRepository assets,
            final AlbumRepository albums,
            final PartnerShareRepository shares,
            final UserRepository users) {
        this.assets = assets;
        this.albums = albums;
        this.shares = shares;
        this.users = users;
    }

    /**
     * Own assets unless tombstoned (hidden ones too); a partner's only while shared and visible per
     * {@link SharedVisibility}. Everything else is 404.
     */
    @Transactional(readOnly = true)
    public Asset readableAsset(final UUID viewer, final UUID assetId) {
        return assets.findById(assetId)
                .filter(asset -> asset.getOwnerId().equals(viewer)
                        ? asset.getStatus() != AssetStatus.DELETED
                        : sharedVisible(viewer, asset))
                .orElseThrow(() -> new NotFoundException("Asset not found"));
    }

    /** Own albums (hidden ones too); a partner's non-hidden albums while shared. */
    @Transactional(readOnly = true)
    public Album readableAlbum(final UUID viewer, final UUID albumId) {
        return albums.findById(albumId)
                .filter(album -> album.getOwnerId().equals(viewer)
                        || !album.isHidden() && shares.existsByKeyOwnerIdAndKeyPartnerId(album.getOwnerId(), viewer))
                .orElseThrow(() -> new NotFoundException("Album not found"));
    }

    /** 404 unless {@code ownerId} shares with {@code viewer}. */
    @Transactional(readOnly = true)
    public void requireShare(final UUID ownerId, final UUID viewer) {
        if (!shares.existsByKeyOwnerIdAndKeyPartnerId(ownerId, viewer)) {
            throw new NotFoundException("Not shared with you");
        }
    }

    /** The viewer's timeline plus owners merged into it; the hidden-only view never includes partners. */
    @Transactional(readOnly = true)
    public TimelineScope timelineScope(final UUID viewer, final boolean hidden, final boolean includeHidden) {
        final Set<UUID> owners = new HashSet<>();
        owners.add(viewer);
        if (!hidden) {
            owners.addAll(shares.ownersMergedFor(viewer));
        }
        return new TimelineScope(viewer, owners, hidden, includeHidden);
    }

    /** One partner's shared library as seen by the viewer. */
    @Transactional(readOnly = true)
    public TimelineScope partnerScope(final UUID viewer, final UUID ownerId) {
        requireShare(ownerId, viewer);
        return new TimelineScope(viewer, Set.of(ownerId), false, false);
    }

    /** Display names by user id. */
    @Transactional(readOnly = true)
    public Map<UUID, String> ownerNames(final Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return users.findAllById(ids).stream().collect(Collectors.toUnmodifiableMap(User::getId, User::getDisplayName));
    }

    /** {@link SharedVisibility} for a loaded asset; does not check that a share exists. */
    @Transactional(readOnly = true)
    public boolean visibleToPartners(final Asset asset) {
        return asset.getStatus() == AssetStatus.ACTIVE && !asset.isHidden() && !assets.inHiddenAlbum(asset.getId());
    }

    private boolean sharedVisible(final UUID viewer, final Asset asset) {
        return asset.getStatus() == AssetStatus.ACTIVE
                && !asset.isHidden()
                && shares.existsByKeyOwnerIdAndKeyPartnerId(asset.getOwnerId(), viewer)
                && !assets.inHiddenAlbum(asset.getId());
    }
}
