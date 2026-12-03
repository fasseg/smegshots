package net.objecthunter.smegshots.error;

import org.springframework.http.HttpStatus;

public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;

    protected ApiException(final HttpStatus status, final String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
