package com.joao.vitrify.search;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.client.ClientDtos.ClientRequest;
import com.joao.vitrify.search.places.PlaceDetails;
import com.joao.vitrify.search.web.WebPresence;
import com.joao.vitrify.search.web.WebSearchClient;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

/** O que o "site" do Google vira no cadastro importado (sem subir o Spring). */
class SearchImporterTest {

    private static final Instant NOW = Instant.parse("2026-12-05T12:00:00Z");

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
        "https://wa.me/+351964446287,                         null,                         null",
        "https://api.whatsapp.com/send?phone=351964446287,    null,                         null",
        "https://www.instagram.com/marcio.lisboa/,            null,                         https://www.instagram.com/marcio.lisboa/",
        "https://eletricista.pt,                              https://eletricista.pt,       null",
        "https://linktr.ee/marcio,                            https://linktr.ee/marcio,     null",
    })
    void linkDoWhatsappNaoViraSite(String googleSite, String website, String instagram) {
        Search search = new Search("PT", null, "Lisboa", null, "eletricista", null, "eletricista, Lisboa, Portugal",
                Search.Filters.NONE, NOW);
        SearchResult result = new SearchResult(null, "ChIJ-teste", "Marcio Lisboa", "Av. Alm. Reis 219, Lisboa",
                "+351 964 446 287", googleSite, LeadScore.classify(googleSite), "electrician", null, null,
                "OPERATIONAL", null, 0, "Lisboa", null, null, NOW, NOW);

        ClientRequest request = SearchImporter.requestFrom(search, result, null, null);

        assertThat(request.website()).isEqualTo(website);
        assertThat(request.instagram()).isEqualTo(instagram);
    }

    /** O Linktree é melhor que nada, mas o site de verdade é melhor que o Linktree; o do Google, se for site, fica. */
    @ParameterizedTest
    @CsvSource({
        "https://linktr.ee/marcio, true,  https://marcio.pt",
        "https://linktr.ee/marcio, false, https://linktr.ee/marcio",
        "https://eletricista.pt,   true,  https://eletricista.pt",
    })
    void oSiteCertoDaWebFicaNoLugarDoLinktree(String googleSite, boolean sure, String website) {
        Search search = new Search("PT", null, "Lisboa", null, "eletricista", null, "eletricista, Lisboa, Portugal",
                Search.Filters.NONE, NOW);
        SearchResult result = new SearchResult(null, "ChIJ-teste", "Marcio Lisboa", "Av. Alm. Reis 219, Lisboa",
                "+351 964 446 287", googleSite, LeadScore.classify(googleSite), "electrician", null, null,
                "OPERATIONAL", null, 0, "Lisboa", null, null, NOW, NOW);
        WebChecks.Check web = new WebChecks.Check("Marcio Lisboa", NOW, new WebPresence.Link("https://marcio.pt", sure),
                null, null, List.of(), WebSearchClient.Provider.TAVILY);

        assertThat(SearchImporter.requestFrom(search, result, null, web).website()).isEqualTo(website);
    }

    /** O link morto nunca vira o "site" da vitrine, venha da ficha ou da memória da busca na web. */
    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
        "null,                      null",
        "https://eletricista.pt,    null",
        "https://marcio.pt,         https://marcio.pt",
    })
    void oSiteForaDoArFicaAParte(String onTheWeb, String website) {
        String dead = "http://www.eletricista.pt/contactos";
        Search search = new Search("PT", null, "Lisboa", null, "eletricista", null, "eletricista, Lisboa, Portugal",
                Search.Filters.NONE, NOW);
        SearchResult result = new SearchResult(null, "ChIJ-teste", "Marcio Lisboa", "Av. Alm. Reis 219, Lisboa",
                "+351 964 446 287", dead, LeadScore.classify(dead), "electrician", null, null,
                "OPERATIONAL", null, 0, "Lisboa", null, null, NOW, NOW);
        result.siteChecked(true, NOW);
        WebChecks.Check web = onTheWeb == null ? null : new WebChecks.Check("Marcio Lisboa", NOW,
                new WebPresence.Link(onTheWeb, true), null, null, List.of(), WebSearchClient.Provider.TAVILY);

        ClientRequest request = SearchImporter.requestFrom(search, result, null, web);

        assertThat(request.website()).isEqualTo(website);
        assertThat(request.deadWebsite()).isEqualTo(dead);
    }

    @Test
    void soAMarcaDoGoogleDeQueAtendeNoClienteVemMarcadaSemElaDecideORamo() {
        JsonMapper json = JsonMapper.builder().build();

        assertThat(SearchImporter.servesAtCustomer(
                json.readValue("{\"pureServiceAreaBusiness\":true}", PlaceDetails.class))).isTrue();
        assertThat(SearchImporter.servesAtCustomer(
                json.readValue("{\"pureServiceAreaBusiness\":false}", PlaceDetails.class))).isNull();
        assertThat(SearchImporter.servesAtCustomer(json.readValue("{}", PlaceDetails.class))).isNull();
        assertThat(SearchImporter.servesAtCustomer(null)).isNull();
        assertThat(PlaceDetails.FIELD_MASK).endsWith(",pureServiceAreaBusiness");
    }
}
