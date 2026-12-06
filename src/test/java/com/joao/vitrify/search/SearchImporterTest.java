package com.joao.vitrify.search;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.client.ClientDtos.ClientRequest;
import com.joao.vitrify.search.places.PlaceDetails;
import java.time.Instant;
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
