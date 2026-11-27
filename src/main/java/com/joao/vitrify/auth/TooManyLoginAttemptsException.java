package com.joao.vitrify.auth;

import com.joao.vitrify.shared.error.ApiException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

/** 429 com Retry-After: o IP passou de 5 tentativas de login no minuto. */
class TooManyLoginAttemptsException extends ApiException {

    private final long retryAfterSeconds;

    TooManyLoginAttemptsException(long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS,
                "Muitas tentativas de login. Tente novamente em " + retryAfterSeconds + " s.");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    @Override
    public void applyHeaders(HttpHeaders headers) {
        headers.set(HttpHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds));
    }
}
