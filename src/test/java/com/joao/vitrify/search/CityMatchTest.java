package com.joao.vitrify.search;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.search.places.PlacesResponse.AddressComponent;
import com.joao.vitrify.search.places.PlacesResponse.Place;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Resultado da cidade pesquisada × de outra cidade (o caso real: Rua Chapecó, em Mandaguaçu). */
class CityMatchTest {

    private static boolean outside(String city, String region, String placeCity, String placeRegion) {
        return CityMatch.of(city, region).outside(List.of(placeCity), placeRegion);
    }

    private static Place place(AddressComponent... components) {
        return new Place("id", null, null, List.of(components), null, null, null, null, null, null, null, null);
    }

    private static AddressComponent component(String type, String longText, String shortText) {
        return new AddressComponent(longText, shortText, List.of(type, "political"));
    }

    @Test
    void mesmaCidadeSemImportarAcentoMaiusculaEspacoNemHifen() {
        assertThat(outside("chapeco", "SC", "Chapecó", "SC")).isFalse();
        assertThat(outside("  São  José dos Pinhais ", "PR", "Sao Jose dos Pinhais", "PR")).isFalse();
        assertThat(outside("Lodz", null, "Łódź", null)).isFalse();
        assertThat(outside("saint denis", null, "Saint-Denis", null)).isFalse();
    }

    @Test
    void outraCidadeFicaDeFora() {
        assertThat(outside("Chapecó", "SC", "Mandaguaçu", "PR")).isTrue();
    }

    @Test
    void mesmoNomeEmOutroEstadoFicaDeForaQuandoOsDoisSaoSigla() {
        assertThat(outside("Bom Jesus", "RS", "Bom Jesus", "PI")).isTrue();
        // Estado por extenso não é comparado: na dúvida, fica.
        assertThat(outside("Bom Jesus", "Rio Grande do Sul", "Bom Jesus", "PI")).isFalse();
    }

    @Test
    void semCidadeNoEnderecoNaDuvidaFica() {
        assertThat(CityMatch.of("Maringá", "PR").outside(List.of(), "PR")).isFalse();
        assertThat(CityMatch.citiesOf(place())).isEmpty();
        assertThat(CityMatch.citiesOf(place(component("locality", " ", " ")))).isEmpty();
    }

    @Test
    void noReinoUnidoACidadeEoPostalTownENaoOCondado() {
        // O caso real: "Birmingham" caía em "West Midlands" e todos os resultados saíam.
        Place birmingham = place(component("postal_town", "Birmingham", "Birmingham"),
                component("administrative_area_level_2", "West Midlands", "West Midlands"),
                component("administrative_area_level_1", "England", "England"));
        Place bairro = place(component("locality", "Kings Heath", "Kings Heath"),
                component("postal_town", "Birmingham", "Birmingham"));
        CityMatch search = CityMatch.of("birmingham", "West midlands");

        assertThat(CityMatch.citiesOf(birmingham)).containsExactly("Birmingham");
        assertThat(search.outside(CityMatch.citiesOf(birmingham), "England")).isFalse();
        assertThat(search.outside(CityMatch.citiesOf(bairro), "England")).isFalse();
        // No cadastro entra a cidade que bateu com a busca, não o bairro.
        assertThat(search.cityOf(CityMatch.citiesOf(bairro))).isEqualTo("Birmingham");
    }

    @Test
    void noBrasilACidadePodeVirSoComoMunicipio() {
        Place chapeco = place(component("administrative_area_level_2", "Chapecó", "Chapecó"),
                component("administrative_area_level_1", "Santa Catarina", "SC"));

        assertThat(CityMatch.citiesOf(chapeco)).containsExactly("Chapecó");
        assertThat(CityMatch.regionOf(chapeco, "BR")).isEqualTo("SC");
    }

    @Test
    void municipioNaoContaQuandoHaLocalidade() {
        // Na Espanha esse campo é a província: Getafe não é Madri.
        Place getafe = place(component("locality", "Getafe", "Getafe"),
                component("administrative_area_level_2", "Madrid", "M"));

        assertThat(CityMatch.of("Madrid", null).outside(CityMatch.citiesOf(getafe), null)).isTrue();
    }

    @Test
    void estadoPorExtensoOndeOEnderecoNaoUsaSigla() {
        Place dublin = place(component("administrative_area_level_1", "County Dublin", "D"));

        assertThat(CityMatch.regionOf(dublin, "IE")).isEqualTo("County Dublin");
    }

    @Test
    void comOsNomesDoGoogleTurimETorino() {
        CityMatch typed = CityMatch.of("Turim", "piemonte");

        assertThat(typed.outside(List.of("Torino"), "Piemonte")).isTrue();
        assertThat(typed.withNames(List.of("Torino")).outside(List.of("Torino"), "Piemonte")).isFalse();
        assertThat(typed.withNames(List.of("Torino")).outside(List.of("Moncalieri"), "Piemonte")).isTrue();
    }
}
