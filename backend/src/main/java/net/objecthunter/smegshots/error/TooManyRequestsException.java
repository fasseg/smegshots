package net.objecthunter.smegshots.error;

import java.time.Duration;

import org.springframework.http.HttpStatus;

/** 429; {@code retryAfter} goes out as the Retry-After header. */
public class TooManyRequestsException extends ApiException {

    private final Duration retryAfter;

    public TooManyRequestsException(final String message, final Duration retryAfter) {
        super(HttpStatus.TOO_MANY_REQUESTS, message);
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
