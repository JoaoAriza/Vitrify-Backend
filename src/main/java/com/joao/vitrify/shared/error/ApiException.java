package com.joao.vitrify.shared.error;

import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

/**
 * Erro de negócio que vira ProblemDetail (RFC 9457) no {@link GlobalExceptionHandler}.
 * A mensagem é o "detail" e vai para a tela: escreva para o usuário, sem dado interno.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final Map<String, String> fieldErrors;

    public ApiException(HttpStatus status, String detail) {
        this(status, detail, Map.of());
    }

    public ApiException(HttpStatus status, String detail, Map<String, String> fieldErrors) {
        super(detail, null, false, false);
        this.status = status;
        this.fieldErrors = Map.copyOf(fieldErrors);
    }

    /** 400 com erro por campo — o frontend mostra cada um embaixo do seu input. */
    public static ApiException invalidFields(Map<String, String> fieldErrors) {
        return new ApiException(HttpStatus.BAD_REQUEST, "Verifique os campos destacados.", fieldErrors);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }

    /** Headers extras da resposta (ex.: Retry-After). */
    public void applyHeaders(HttpHeaders headers) {
        // nenhum por padrão
    }
}
