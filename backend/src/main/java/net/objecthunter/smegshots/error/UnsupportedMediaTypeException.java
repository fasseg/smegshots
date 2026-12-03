package net.objecthunter.smegshots.error;

import org.springframework.http.HttpStatus;

public class UnsupportedMediaTypeException extends ApiException {

    public UnsupportedMediaTypeException(final String message) {
        super(HttpStatus.UNSUPPORTED_MEDIA_TYPE, message);
    }
}
