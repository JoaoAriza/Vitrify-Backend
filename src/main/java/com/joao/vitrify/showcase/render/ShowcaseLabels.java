package com.joao.vitrify.showcase.render;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;

/**
 * Rótulos da vitrine no idioma do cliente ("Serviços"/"Services"/"Servicios"…), de
 * showcase/i18n/labels_{locale}.properties (UTF-8). O arquivo base é o inglês.
 *
 * <p>Sem fallback para o idioma da JVM: num Windows em português, um idioma sem arquivo
 * cairia no pt-BR em vez do inglês, e o resultado mudaria conforme a máquina.
 */
public final class ShowcaseLabels {

    private static final String BUNDLE = "showcase/i18n/labels";
    private static final ResourceBundle.Control NO_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    /** Países de inglês britânico: "Restroom" e "Takeout" soam americanos para o cliente de lá. */
    private static final Set<String> BRITISH = Set.of("GB", "IE", "AU", "NZ");

    private ShowcaseLabels() {
    }

    /** Os rótulos no idioma do site, com as palavras do país do cliente. */
    static Map<String, String> forClient(String languageTag, String countryCode) {
        boolean british = "en".equals(languageTag) && countryCode != null && BRITISH.contains(countryCode);
        return forLocale(british ? "en-GB" : languageTag);
    }

    public static Map<String, String> forLocale(String languageTag) {
        ResourceBundle bundle = ResourceBundle.getBundle(BUNDLE, Locale.forLanguageTag(languageTag), NO_FALLBACK);
        Map<String, String> labels = new HashMap<>();
        for (String key : bundle.keySet()) {
            labels.put(key, bundle.getString(key));
        }
        return Collections.unmodifiableMap(labels);
    }
}
