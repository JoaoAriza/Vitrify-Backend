package com.joao.vitrify.search;

import java.text.Normalizer;
import java.util.Locale;

/**
 * O resultado é da cidade pesquisada? O Text Search casa o texto também com o nome do lugar e
 * da rua — "padaria, Chapecó, SC" trouxe a "Padaria mercearia Chapecó", na Rua Chapecó de
 * Mandaguaçu (PR). A cidade vem dos componentes do endereço que o Google devolve.
 *
 * <p>Comparação sem acento, maiúsculas nem espaços extras ("chapeco" = "Chapecó"). Na dúvida
 * fica: sem cidade no endereço, o resultado entra. O estado só conta quando os dois lados são
 * sigla ("SC" × "PR"); nome por extenso ("Santa Catarina") não é comparado.
 */
final class CityMatch {

    private CityMatch() {
    }

    static boolean outside(String searchCity, String searchRegion, String placeCity, String placeRegion) {
        if (placeCity == null || placeCity.isBlank() || searchCity == null || searchCity.isBlank()) {
            return false;
        }
        if (!normalize(placeCity).equals(normalize(searchCity))) {
            return true;
        }
        return isCode(searchRegion) && isCode(placeRegion)
                && !searchRegion.trim().equalsIgnoreCase(placeRegion.trim());
    }

    static String normalize(String value) {
        String noAccents = Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return noAccents.toLowerCase(Locale.ROOT).trim().replaceAll("\\s+", " ");
    }

    private static boolean isCode(String region) {
        return region != null && region.trim().matches("[A-Za-z]{2}");
    }
}
