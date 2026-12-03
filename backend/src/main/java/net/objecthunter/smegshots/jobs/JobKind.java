package net.objecthunter.smegshots.jobs;

/** What a background job does; clients may use it to group or label entries. */
public enum JobKind {
    LIBRARY_SCAN,
    LIBRARY_SCAN_ALL,
    LIBRARY_DATE_REREAD,
    UPLOAD_DATE_REREAD,
    CAPTURE_DATE_BACKFILL,
    VIDEO_LOCATION_BACKFILL,
    THUMBNAIL_BACKFILL,
    TRASH_PURGE,
    UPLOAD_SESSION_PURGE,
    BACKUP,
    BACKUP_CHECK
}
