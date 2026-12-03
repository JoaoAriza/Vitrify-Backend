package com.joao.vitrify.shared.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** O nome do negócio em pasta e em endereço. */
class PlainTextTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            Delícias da Mari           | delicias-da-mari
            Złota Łódź                 | zlota-lodz
            Müller & Söhne GmbH        | muller-sohne-gmbh
            O'Brien's Car Wash (24/7)  | o-brien-s-car-wash-24-7
            ../../etc\\con:*?"<>       | etc-con
            """)
    void slugSoTemLetraNumeroEHifen(String name, String expected) {
        assertThat(PlainText.slug(name, 40)).isEqualTo(expected);
    }

    @Test
    void slugCortaNoTamanhoSemHifenSobrando() {
        assertThat(PlainText.slug("Padaria e Confeitaria", 10)).isEqualTo("padaria-e");
    }

    @Test
    void slugVazioSemLetraLatina() {
        assertThat(PlainText.slug("寿司", 40)).isEmpty();
        assertThat(PlainText.slug(null, 40)).isEmpty();
    }
}
