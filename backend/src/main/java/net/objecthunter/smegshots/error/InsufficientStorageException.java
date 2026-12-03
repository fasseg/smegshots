package net.objecthunter.smegshots.error;

import org.springframework.http.HttpStatus;

public class InsufficientStorageException extends ApiException {

    public InsufficientStorageException(final String message) {
        super(HttpStatus.INSUFFICIENT_STORAGE, message);
    }
}
