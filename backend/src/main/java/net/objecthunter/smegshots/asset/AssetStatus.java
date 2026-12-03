package net.objecthunter.smegshots.asset;

public enum AssetStatus {
    /** Visible in the timeline. */
    ACTIVE,
    /** In the trash, restorable until the retention period ends. */
    TRASHED,
    /** Files are gone; the row remains as a tombstone so devices do not re-upload the same content. */
    DELETED
}
