package com.joao.vitrify.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.search.PlaceTypes;
import com.joao.vitrify.shared.i18n.SupportedLocales;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** As categorias da lista nos 8 idiomas: usadas na busca do Google e na vitrine. */
class CategoryNamesTest {

    @Test
    void todoTipoDaListaTemNomeEmTodosOsIdiomas() {
        for (PlaceTypes.PlaceType type : PlaceTypes.CURATED) {
            assertThat(CategoryNames.ofType(type.type(), "pt-BR")).isEqualTo(type.label());
            for (String locale : SupportedLocales.ALL) {
                assertThat(CategoryNames.ofType(type.type(), locale)).as(type.type() + " " + locale).isNotBlank();
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
        "Lava-rápido, en, Car wash", "lava rapido, de, Autowaschanlage", "Advocacia, it, Studio legale",
        "Encanador, pt-PT, Canalizador", "Padaria, pl, Piekarnia", "Salão de beleza, es, Salón de belleza",
        "Padaria, pt-BR, Padaria",
        // Digitada fora da lista, ou já no idioma do cliente: fica como está.
        "Estética automotiva, en, Estética automotiva", "Car detailing, en, Car detailing"})
    void categoriaDoCadastroNoIdiomaDoCliente(String category, String locale, String expected) {
        assertThat(CategoryNames.localized(category, locale)).isEqualTo(expected);
    }

    @Test
    void semCategoriaNaoQuebra() {
        assertThat(CategoryNames.localized(null, "en")).isNull();
        assertThat(CategoryNames.localized("", "en")).isEmpty();
    }
}
