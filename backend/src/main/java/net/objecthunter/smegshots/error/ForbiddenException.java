package net.objecthunter.smegshots.error;

import org.springframework.http.HttpStatus;

public class ForbiddenException extends ApiException {

    public ForbiddenException(final String message) {
        super(HttpStatus.FORBIDDEN, message);
    }
}
