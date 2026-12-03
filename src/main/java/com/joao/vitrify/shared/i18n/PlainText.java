package com.joao.vitrify.shared.i18n;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Para comparar nomes escritos de jeitos diferentes: "Chapecó" = "chapeco", "Łódź" = "Lodz",
 * "Saint-Denis" = "saint denis". Só para comparar — nunca para mostrar. E o nome que vai em
 * endereço e em pasta ({@link #slug}).
 */
public final class PlainText {

    private PlainText() {
    }

    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                // Letras que o Unicode não separa em letra + acento.
                .replace("ł", "l").replace("ø", "o").replace("đ", "d").replace("ß", "ss").replace("æ", "ae")
                .replaceAll("[-'’.]", " ")
                .trim()
                .replaceAll("\\s+", " ");
    }

    /**
     * "Barbearia São João" → "barbearia-sao-joao": só a-z, 0-9 e hífen, sem hífen sobrando nas pontas.
     * Vazio se o nome não tem nenhuma letra latina nem número.
     */
    public static String slug(String value, int maxLength) {
        String slug = normalize(value).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        return slug.length() > maxLength ? slug.substring(0, maxLength).replaceAll("-+$", "") : slug;
    }

    public static boolean same(String a, String b) {
        return normalize(a).equals(normalize(b));
    }
}
