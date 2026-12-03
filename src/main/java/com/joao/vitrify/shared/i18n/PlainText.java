package com.joao.vitrify.shared.i18n;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Para comparar nomes escritos de jeitos diferentes: "Chapecó" = "chapeco", "Łódź" = "Lodz",
 * "Saint-Denis" = "saint denis". Só para comparar — nunca para mostrar.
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

    public static boolean same(String a, String b) {
        return normalize(a).equals(normalize(b));
    }
}
