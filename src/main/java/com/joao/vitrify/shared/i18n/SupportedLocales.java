package com.joao.vitrify.shared.i18n;

import java.util.List;

/**
 * Idiomas com template de mensagem (V3) e, a partir da fase 3, rótulos de vitrine.
 * Idioma fora desta lista não tem como abordar o cliente, então o cadastro recusa.
 */
public final class SupportedLocales {

    public static final List<String> ALL = List.of("pt-BR", "pt-PT", "es", "en", "fr", "de", "it", "pl");

    private SupportedLocales() {
    }

    public static boolean isSupported(String locale) {
        return locale != null && ALL.contains(locale);
    }
}
