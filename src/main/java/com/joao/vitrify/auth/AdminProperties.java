package com.joao.vitrify.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Credenciais do seed do admin, vindas de ADMIN_EMAIL / ADMIN_PASSWORD no .env. */
@ConfigurationProperties(prefix = "app.admin")
public record AdminProperties(String email, String password) {

    /** Sem a senha no toString — o record geraria um com ela, e toString acaba em log. */
    @Override
    public String toString() {
        return "AdminProperties[email=" + (email == null || email.isBlank() ? "<vazio>" : "<definido>")
                + ", password=<oculta>]";
    }
}
