package net.objecthunter.smegshots.error;

import org.springframework.http.HttpStatus;

public class ContentTooLargeException extends ApiException {

    public ContentTooLargeException(final String message) {
        super(HttpStatus.CONTENT_TOO_LARGE, message);
    }
}
