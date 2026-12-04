package com.joao.vitrify.search;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.search.grid.GridPlanner.Bounds;
import com.joao.vitrify.search.places.PlacesResponse.AddressComponent;
import com.joao.vitrify.search.places.PlacesResponse.Location;
import com.joao.vitrify.search.places.PlacesResponse.Place;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Resultado da cidade pesquisada × de outra cidade (o caso real: Rua Chapecó, em Mandaguaçu). */
class CityMatchTest {

    private static boolean outside(String city, String region, String placeCity, String placeRegion) {
        return CityMatch.of(city, region).outside(in(placeCity), placeRegion);
    }

    private static Place place(AddressComponent... components) {
        return place(null, components);
    }

    private static Place place(Location location, AddressComponent... components) {
        return new Place("id", null, null, List.of(components), null, null, null, null, null, null, null, null,
                location);
    }

    /** Um lugar com esta localidade no endereço. */
    private static Place in(String locality) {
        return place(component("locality", locality, locality));
    }

    private static Place in(String locality, double latitude, double longitude) {
        return place(new Location(latitude, longitude), component("locality", locality, locality));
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
        assertThat(outside("Niterói", "Rio", "Niterói", "RJ")).isFalse();
    }

    @Test
    void semCidadeNoEnderecoNaDuvidaFica() {
        assertThat(CityMatch.of("Maringá", "PR").outside(place(), "PR")).isFalse();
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
        assertThat(search.outside(birmingham, "England")).isFalse();
        assertThat(search.outside(bairro, "England")).isFalse();
        // No cadastro entra a cidade que bateu com a busca, não o bairro.
        assertThat(search.cityOf(bairro)).isEqualTo("Birmingham");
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

        assertThat(CityMatch.of("Madrid", null).outside(getafe, null)).isTrue();
    }

    @Test
    void estadoPorExtensoOndeOEnderecoNaoUsaSigla() {
        Place dublin = place(component("administrative_area_level_1", "County Dublin", "D"));

        assertThat(CityMatch.regionOf(dublin, "IE")).isEqualTo("County Dublin");
    }

    @Test
    void comOsNomesDoGoogleTurimETorino() {
        CityMatch typed = CityMatch.of("Turim", "piemonte");

        assertThat(typed.outside(in("Torino"), "Piemonte")).isTrue();
        assertThat(typed.withNames(List.of("Torino")).outside(in("Torino"), "Piemonte")).isFalse();
        assertThat(typed.withNames(List.of("Torino")).outside(in("Moncalieri"), "Piemonte")).isTrue();
    }

    @Test
    void oDistritoPostalNaoMudaACidade() {
        // O caso real: 28 dos 60 resultados de Dublin saíram como "de outra cidade".
        CityMatch dublin = CityMatch.of("dublin", null);

        assertThat(dublin.outside(in("Dublin 8"), null)).isFalse();
        assertThat(dublin.outside(in("Dublin 6W"), null)).isFalse();
        assertThat(dublin.outside(in("Rathfarnham"), null)).isTrue();
        assertThat(dublin.cityOf(in("Dublin 8"))).isEqualTo("Dublin");
        // Quem digitou o distrito quer só ele.
        assertThat(CityMatch.of("Dublin 8", null).outside(in("Dublin 8"), null)).isFalse();
        assertThat(CityMatch.of("Dublin 8", null).outside(in("Dublin 1"), null)).isTrue();
        assertThat(CityMatch.of("Dublin 8", null).cityOf(in("Dublin 8"))).isEqualTo("Dublin 8");
    }

    // ── Austrália: no endereço só tem o bairro ────────────────────────────────

    private static final Place BRISBANE_CITY = in("Brisbane City", -27.4698, 153.0251);
    private static final Place WEST_END = in("West End", -27.4818, 153.0120);
    private static final Place FORTITUDE_VALLEY = in("Fortitude Valley", -27.4570, 153.0350);
    private static final Place GOLD_COAST = in("Surfers Paradise", -28.0023, 153.4145);
    private static final Place LAUNCESTON = in("Launceston", -41.4332, 147.1441);

    @Test
    void naAustraliaOBairroPertoDoCentroEDaCidade() {
        // O caso real: os 60 resultados de "barbearia, Brisbane" saíram como "de outra cidade".
        CityMatch typed = CityMatch.of("brisbane", null);
        assertThat(typed.outside(WEST_END, "QLD")).isTrue();

        CityMatch brisbane = typed.withSuburbs("AU", List.of(LAUNCESTON, WEST_END, BRISBANE_CITY, GOLD_COAST));

        assertThat(brisbane.outside(BRISBANE_CITY, "QLD")).isFalse();
        assertThat(brisbane.outside(WEST_END, "QLD")).isFalse();
        assertThat(brisbane.outside(FORTITUDE_VALLEY, "QLD")).isFalse();
        assertThat(brisbane.outside(GOLD_COAST, "QLD")).isTrue();
        assertThat(brisbane.outside(LAUNCESTON, "TAS")).isTrue();
        // No cadastro entra a cidade, não o bairro (que já está no endereço).
        assertThat(brisbane.cityOf(WEST_END)).isEqualTo("Brisbane");
        assertThat(brisbane.cityOf(BRISBANE_CITY)).isEqualTo("Brisbane");
    }

    @Test
    void semONomeDaCidadeEmNenhumEnderecoOCentroEODosResultados() {
        CityMatch brisbane = CityMatch.of("Brisbane", null)
                .withSuburbs("AU", List.of(LAUNCESTON, WEST_END, FORTITUDE_VALLEY));

        assertThat(brisbane.outside(WEST_END, "QLD")).isFalse();
        assertThat(brisbane.outside(LAUNCESTON, "TAS")).isTrue();
    }

    @Test
    void oEstadoDigitadoContinuaValendoNaAustralia() {
        CityMatch brisbane = CityMatch.of("Brisbane", "qld").withSuburbs("AU", List.of(BRISBANE_CITY));

        assertThat(brisbane.outside(WEST_END, "QLD")).isFalse();
        assertThat(brisbane.outside(WEST_END, "NSW")).isTrue();
    }

    @Test
    void naAustraliaSemALocalizacaoValeSoONome() {
        CityMatch perth = CityMatch.of("Perth", null).withSuburbs("AU", List.of(in("Perth"), in("Subiaco")));

        assertThat(perth.outside(in("Perth"), "WA")).isFalse();
        assertThat(perth.outside(in("Subiaco"), "WA")).isTrue();
    }

    @Test
    void naGradeAAreaEAQueOGoogleDeuParaACidade() {
        Bounds box = new Bounds(-27.7, 152.7, -27.0, 153.3);

        assertThat(CityMatch.of("Brisbane", null).within("AU", box).outside(WEST_END, "QLD")).isFalse();
        assertThat(CityMatch.of("Brisbane", null).within("AU", box).outside(GOLD_COAST, "QLD")).isTrue();
    }

    @Test
    void nosOutrosPaisesPertoNaoBasta() {
        // Getafe fica a 13 km do centro de Madri e é outra cidade.
        Place madrid = in("Madrid", 40.4168, -3.7038);
        Place getafe = in("Getafe", 40.3083, -3.7327);

        assertThat(CityMatch.of("Madrid", null).withSuburbs("ES", List.of(madrid, getafe)).outside(getafe, null))
                .isTrue();
    }
}
