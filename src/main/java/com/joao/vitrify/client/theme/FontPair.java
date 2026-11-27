package com.joao.vitrify.client.theme;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/**
 * Pares de fontes curados (título / texto). Todas OFL — na fase 3 os woff2 vão embutidos
 * na vitrine (nada de Google Fonts remoto: GDPR para clientes da UE, HANDOFF §4.4).
 */
public enum FontPair {
    MODERNA("moderna", "Poppins", "Inter"),
    ELEGANTE("elegante", "Playfair Display", "Lato"),
    CLASSICA("classica", "Merriweather", "Open Sans"),
    AMIGAVEL("amigavel", "Nunito", "Nunito"),
    FORTE("forte", "Montserrat", "Open Sans"),
    EDITORIAL("editorial", "DM Serif Display", "DM Sans");

    private final String code;
    private final String heading;
    private final String body;

    FontPair(String code, String heading, String body) {
        this.code = code;
        this.heading = heading;
        this.body = body;
    }

    @JsonValue
    public String code() {
        return code;
    }

    public String heading() {
        return heading;
    }

    public String body() {
        return body;
    }

    @JsonCreator
    public static FontPair fromCode(String code) {
        return Arrays.stream(values())
                .filter(f -> f.code.equals(code))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("par de fontes desconhecido: " + code));
    }
}
