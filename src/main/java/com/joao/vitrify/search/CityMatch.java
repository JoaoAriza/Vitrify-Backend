package com.joao.vitrify.search;

import com.joao.vitrify.search.places.PlacesResponse;
import com.joao.vitrify.shared.i18n.PlainText;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * O resultado é da cidade pesquisada? O Text Search casa o texto também com o nome do lugar e
 * da rua — "padaria, Chapecó, SC" trouxe a "Padaria mercearia Chapecó", na Rua Chapecó de
 * Mandaguaçu (PR). A cidade vem dos componentes do endereço que o Google devolve.
 *
 * <p>Cada país guarda a cidade num campo diferente: locality na maioria, postal_town no Reino
 * Unido, administrative_area_level_2 no Brasil. Comparação sem acento, maiúsculas, hífen nem
 * espaços extras ("chapeco" = "Chapecó"). Na dúvida fica: sem cidade no endereço, o resultado
 * entra. O estado só conta quando os dois lados são sigla ("SC" × "PR"); nome por extenso
 * ("Santa Catarina") não é comparado.
 */
final class CityMatch {

    /** Países em que o endereço leva a sigla do estado; nos outros a "sigla" do Google é "D", "VE"… */
    private static final Set<String> REGION_CODE_COUNTRIES = Set.of("BR", "US", "CA", "AU");

    /** Os nomes aceitos (o digitado e os do Google) e o estado digitado. */
    private final Set<String> names;
    private final String region;

    private CityMatch(Set<String> names, String region) {
        this.names = names;
        this.region = region;
    }

    static CityMatch of(String city, String region) {
        return new CityMatch(normalized(List.of(city)), region);
    }

    /** Aceita também os nomes que o Google dá à cidade ("Turim" → "Torino"). */
    CityMatch withNames(Collection<String> more) {
        return new CityMatch(Stream.concat(names.stream(), normalized(more).stream())
                .collect(Collectors.toUnmodifiableSet()), region);
    }

    private static Set<String> normalized(Collection<String> names) {
        return names.stream().map(PlainText::normalize).filter(n -> !n.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** O nome bate (sem olhar o estado); sem cidade no endereço, não bate nem deixa de bater. */
    boolean matches(List<String> placeCities) {
        return placeCities.stream().map(PlainText::normalize).anyMatch(names::contains);
    }

    boolean outside(List<String> placeCities, String placeRegion) {
        if (placeCities.isEmpty() || names.isEmpty()) {
            return false;
        }
        return !matches(placeCities)
                || isCode(region) && isCode(placeRegion) && !region.trim().equalsIgnoreCase(placeRegion.trim());
    }

    /** O nome para o cadastro: o que bateu com a busca ou, sem nenhum, o primeiro. */
    String cityOf(List<String> placeCities) {
        return placeCities.stream().filter(c -> names.contains(PlainText.normalize(c))).findFirst()
                .orElse(placeCities.isEmpty() ? null : placeCities.getFirst());
    }

    /**
     * Os nomes da cidade no endereço: a localidade e a cidade postal (no Reino Unido o bairro
     * pode vir como locality e a cidade como postal_town); sem as duas, o município.
     */
    static List<String> citiesOf(PlacesResponse.Place place) {
        List<String> cities = components(place, "locality", "postal_town");
        return cities.isEmpty()
                ? components(place, "administrative_area_level_2", "administrative_area_level_3") : cities;
    }

    /** O estado: sigla só onde o endereço usa sigla; nos outros países, por extenso. */
    static String regionOf(PlacesResponse.Place place, String countryCode) {
        return place.component("administrative_area_level_1", REGION_CODE_COUNTRIES.contains(countryCode));
    }

    private static List<String> components(PlacesResponse.Place place, String... types) {
        return Stream.of(types).map(type -> place.component(type, false))
                .filter(Objects::nonNull).filter(name -> !name.isBlank()).distinct().toList();
    }

    private static boolean isCode(String region) {
        return region != null && region.trim().matches("[A-Za-z]{2}");
    }
}
