package com.joao.vitrify.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

    @Test
    void exigePeloMenos12Caracteres() {
        assertThat(PasswordPolicy.validateNew("12345678901")).isPresent();
        assertThat(PasswordPolicy.validateNew("123456789012")).isEmpty();
        assertThat(PasswordPolicy.validateNew(null)).isPresent();
    }

    @Test
    void contaCaracteresENaoUnidadesUtf16() {
        // 12 emojis = 24 unidades UTF-16, mas 12 caracteres (e 48 bytes).
        assertThat(PasswordPolicy.validateNew("🔒".repeat(12))).isEmpty();
        assertThat(PasswordPolicy.validateNew("🔒".repeat(11))).isPresent();
    }

    @Test
    void recusaMaisDe72BytesPorqueOBcryptIgnoraORestante() {
        assertThat(PasswordPolicy.validateNew("a".repeat(72))).isEmpty();
        assertThat(PasswordPolicy.validateNew("a".repeat(73))).hasValueSatisfying(
                message -> assertThat(message).contains("72 bytes"));
        // 37 "ã" = 37 caracteres, mas 74 bytes em UTF-8.
        assertThat(PasswordPolicy.validateNew("ã".repeat(37))).isPresent();
    }
}
