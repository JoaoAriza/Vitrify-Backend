package com.joao.vitrify.showcase;

import com.joao.vitrify.shared.i18n.PlainText;
import java.security.SecureRandom;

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
        String name = PlainText.slug(businessName, MAX_NAME_LENGTH);
        return (name.isEmpty() ? "vitrine" : name) + "-" + template.code() + "-" + randomSuffix(8);
    }

    private static String randomSuffix(int length) {
        StringBuilder out = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return out.toString();
    }
}
