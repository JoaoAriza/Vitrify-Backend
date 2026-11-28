package com.joao.vitrify.showcase;

import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Locale;

/**
 * Slug da vitrine: "barbearia-navalha-classico-k3j9x2m4". Legível e com sufixo aleatório,
 * já pensando na publicação pública futura (HANDOFF §4.4): ninguém adivinha a vitrine de
 * outro cliente trocando o nome na URL.
 */
final class Slugs {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789"; // sem l/1/o/0
    private static final int MAX_NAME_LENGTH = 40;

    private Slugs() {
    }

    static String next(String businessName, TemplateCode template) {
        return slugify(businessName) + "-" + template.code() + "-" + randomSuffix(8);
    }

    static String slugify(String text) {
        String ascii = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String slug = ascii.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        if (slug.length() > MAX_NAME_LENGTH) {
            slug = slug.substring(0, MAX_NAME_LENGTH).replaceAll("-+$", "");
        }
        return slug.isEmpty() ? "vitrine" : slug;
    }

    private static String randomSuffix(int length) {
        StringBuilder out = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return out.toString();
    }
}
