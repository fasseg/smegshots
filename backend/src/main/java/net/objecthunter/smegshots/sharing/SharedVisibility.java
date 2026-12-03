package net.objecthunter.smegshots.sharing;

/**
 * What a partner may see of an owner's asset {@code a}: active, not hidden and not in any hidden album.
 * Kept as constants so repository queries can inline them.
 */
public final class SharedVisibility {

    public static final String JPQL = """
            a.status = net.objecthunter.smegshots.asset.AssetStatus.ACTIVE and a.hidden = false
              and not exists (select 1 from AlbumAsset hm, Album hal
                              where hm.key.albumId = hal.id and hm.key.assetId = a.id and hal.hidden = true)""";

    public static final String SQL = """
            a.status = 'ACTIVE' and a.hidden = false
              and not exists (select 1 from album_assets hm join albums hal on hal.id = hm.album_id
                              where hm.asset_id = a.id and hal.hidden)""";

    private SharedVisibility() {
    }
}
