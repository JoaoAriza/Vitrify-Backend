package com.joao.vitrify.shared.web;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Normaliza os links do cadastro. Esses valores viram href na vitrine: só http(s) passa
 * — "javascript:alert(1)" num campo de site seria XSS no HTML gerado.
 */
public final class Urls {

    private static final Pattern HANDLE = Pattern.compile("^@?([A-Za-z0-9._-]{1,60})$");

    private Urls() {
    }

    /** "padaria.com.br" → "https://padaria.com.br". Vazio se não for um link http(s) válido. */
    public static Optional<String> website(String raw) {
        String value = raw.trim();
        var scheme = SCHEME.matcher(value);
        // "javascript:…", "mailto:…", "https://…" têm esquema explícito → só http(s) passa.
        // "padaria.com.br:8080/x" não: o "esquema" teria ponto, então é host sem esquema.
        if (scheme.find() && !scheme.group(1).contains(".")) {
            return httpUrl(value);
        }
        return httpUrl("https://" + value);
    }

    private static final Pattern SCHEME = Pattern.compile("^([A-Za-z][A-Za-z0-9+.-]*):");

    /** "@padaria", "padaria" ou o link do perfil → link do perfil. */
    public static Optional<String> instagram(String raw) {
        return profile(raw, "https://www.instagram.com/", "instagram.com", "instagr.am");
    }

    /** Nome da página ou o link → link da página. */
    public static Optional<String> facebook(String raw) {
        return profile(raw, "https://www.facebook.com/", "facebook.com", "fb.com", "fb.me");
    }

    private static Optional<String> profile(String raw, String base, String... hosts) {
        String value = raw.trim();
        var handle = HANDLE.matcher(value);
        if (handle.matches()) {
            return Optional.of(base + handle.group(1));
        }
        Optional<String> url = website(value);
        return url.filter(u -> {
            String host = URI.create(u).getHost().toLowerCase(Locale.ROOT);
            for (String allowed : hosts) {
                if (host.equals(allowed) || host.endsWith("." + allowed)) {
                    return true;
                }
            }
            return false;
        });
    }

    private static Optional<String> httpUrl(String value) {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) {
                return Optional.empty();
            }
            if (uri.getHost() == null || !uri.getHost().contains(".")) {
                return Optional.empty();
            }
            return Optional.of(uri.toString());
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }
}
