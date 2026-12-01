package com.joao.vitrify.search;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Resultado da cidade pesquisada × de outra cidade (o caso real: Rua Chapecó, em Mandaguaçu). */
class CityMatchTest {

    @Test
    void mesmaCidadeSemImportarAcentoMaiusculaOuEspaco() {
        assertThat(CityMatch.outside("chapeco", "SC", "Chapecó", "SC")).isFalse();
        assertThat(CityMatch.outside("  São  José dos Pinhais ", "PR", "Sao Jose dos Pinhais", "PR")).isFalse();
    }

    @Test
    void outraCidadeFicaDeFora() {
        assertThat(CityMatch.outside("Chapecó", "SC", "Mandaguaçu", "PR")).isTrue();
    }

    @Test
    void mesmoNomeEmOutroEstadoFicaDeForaQuandoOsDoisSaoSigla() {
        assertThat(CityMatch.outside("Bom Jesus", "RS", "Bom Jesus", "PI")).isTrue();
        // Estado por extenso não é comparado: na dúvida, fica.
        assertThat(CityMatch.outside("Bom Jesus", "Rio Grande do Sul", "Bom Jesus", "PI")).isFalse();
    }

    @Test
    void semCidadeNoEnderecoNaDuvidaFica() {
        assertThat(CityMatch.outside("Maringá", "PR", null, null)).isFalse();
        assertThat(CityMatch.outside("Maringá", "PR", " ", "PR")).isFalse();
    }
}
