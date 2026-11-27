package com.joao.vitrify.auth;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Regras de senha.
 *
 * <p>O teto de 72 bytes não é escolha de produto: o BCrypt só usa os primeiros 72 bytes
 * (e o encoder do Spring Security recusa senhas maiores). Em UTF-8, acento conta 2 bytes.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_BYTES = 72;

    private PasswordPolicy() {
    }

    /** Mensagem de erro para uma nova senha, ou vazio se ela atende a política. */
    public static Optional<String> validateNew(String password) {
        if (password == null || password.codePointCount(0, password.length()) < MIN_LENGTH) {
            return Optional.of("A senha precisa ter pelo menos " + MIN_LENGTH + " caracteres.");
        }
        if (!fitsBcrypt(password)) {
            return Optional.of("A senha pode ter no máximo " + MAX_BYTES + " bytes (acentos contam 2).");
        }
        return Optional.empty();
    }

    public static boolean fitsBcrypt(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }
}
