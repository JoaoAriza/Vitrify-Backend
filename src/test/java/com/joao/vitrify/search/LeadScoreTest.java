package com.joao.vitrify.search;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.search.LeadScore.WebsiteKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Classificação do site (NONE/SOCIAL/SITE) e score do lead — HANDOFF §4.2 e §8. */
class LeadScoreTest {

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
        "null, NONE",
        "'   ', NONE",
        "https://www.instagram.com/padaria/, SOCIAL",
        "instagram.com/padaria, SOCIAL",
        "https://m.facebook.com/padaria, SOCIAL",
        "https://linktr.ee/padaria, SOCIAL",
        "https://bio.site/padaria, SOCIAL",
        "https://taplink.cc/padaria, SOCIAL",
        "https://wa.me/5544999998888, SOCIAL",
        "https://padaria.com.br, SITE",
        "https://instagram.com.padaria-falsa.com, SITE",
        "https://www.padariainstagram.com, SITE",
    })
    void classificaOSite(String url, WebsiteKind expected) {
        assertThat(LeadScore.classify(url)).isEqualTo(expected);
    }

    @Test
    void scoreSomaSemSiteCelularEAvaliacoes() {
        assertThat(LeadScore.score(WebsiteKind.DEAD, true, 20)).isEqualTo(80);
        assertThat(LeadScore.score(WebsiteKind.NONE, true, 20)).isEqualTo(70);
        assertThat(LeadScore.score(WebsiteKind.SOCIAL, true, 19)).isEqualTo(50);
        assertThat(LeadScore.score(WebsiteKind.SITE, false, null)).isZero();
        assertThat(LeadScore.score(WebsiteKind.SITE, false, 500)).isEqualTo(10);
    }

    @Test
    void textoDaBuscaComoNoHandoff() {
        assertThat(SearchService.textQuery("padaria", "Zona 7", "Maringá", "PR", "Brasil"))
                .isEqualTo("padaria Zona 7, Maringá, PR, Brasil");
        assertThat(SearchService.textQuery("barbearia", null, "Lisboa", null, "Portugal"))
                .isEqualTo("barbearia, Lisboa, Portugal");
    }
}
