package net.objecthunter.smegshots.backup;

/** A backup step failed; the message is written for the admin. */
public class BackupException extends RuntimeException {

    public BackupException(final String message) {
        super(message);
    }

    public BackupException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
