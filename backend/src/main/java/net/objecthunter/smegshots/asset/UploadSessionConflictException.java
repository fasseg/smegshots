package net.objecthunter.smegshots.asset;

/** 409 whose body is the session, so the client can resync to the server's offset. */
public class UploadSessionConflictException extends RuntimeException {

    private final transient UploadSessionDto session;

    public UploadSessionConflictException(final UploadSessionDto session, final String message) {
        super(message);
        this.session = session;
    }

    public UploadSessionDto session() {
        return session;
    }
}
