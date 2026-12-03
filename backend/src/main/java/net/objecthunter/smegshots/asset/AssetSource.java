package net.objecthunter.smegshots.asset;

public enum AssetSource {
    /** Uploaded by a device or the web app; stored below the storage root; deletable. */
    UPLOAD,
    /** Indexed in place from a read-only directory on the server; can be trashed but never deleted. */
    EXTERNAL
}
