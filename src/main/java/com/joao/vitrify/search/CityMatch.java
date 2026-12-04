package com.joao.vitrify.search;

import com.joao.vitrify.search.grid.GridPlanner.Bounds;
import com.joao.vitrify.search.places.PlacesResponse;
import com.joao.vitrify.shared.i18n.PlainText;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * O resultado é da cidade pesquisada? O Text Search casa o texto também com o nome do lugar e
 * da rua — "padaria, Chapecó, SC" trouxe a "Padaria mercearia Chapecó", na Rua Chapecó de
 * Mandaguaçu (PR). A cidade vem dos componentes do endereço que o Google devolve.
 *
 * <p>Cada país guarda a cidade num campo diferente: locality na maioria, postal_town no Reino
 * Unido, administrative_area_level_2 no Brasil. Comparação sem acento, maiúsculas, hífen nem
 * espaços extras ("chapeco" = "Chapecó"), e o número do distrito postal não muda a cidade
 * ("Dublin 8" = "Dublin"). Na dúvida fica: sem cidade no endereço, o resultado entra. O estado só
 * conta quando os dois lados são sigla ("SC" × "PR"); nome por extenso ("Santa Catarina") não é
 * comparado.
 *
 * <p>Na Austrália o endereço só tem o bairro: "West End", "Fortitude Valley", e nenhum "Brisbane".
 * Lá vale também a localização: perto do centro dos resultados é da cidade ({@link #withSuburbs}).
 */
final class CityMatch {

    /** Países em que o endereço leva a sigla do estado; nos outros a "sigla" do Google é "D", "VE"… */
    private static final Set<String> REGION_CODE_COUNTRIES = Set.of("BR", "US", "CA", "AU");

    /** Países em que a localidade do endereço é o bairro, e o nome da cidade não aparece. */
    private static final Set<String> SUBURB_COUNTRIES = Set.of("AU");
    /**
     * Do centro até a borda da área aceita. Pega os subúrbios de Brisbane e de Perth, e deixa fora
     * as cidades vizinhas: Rockingham fica a 40 km de Perth; Gold Coast, a 70 km de Brisbane.
     */
    static final double SUBURB_KM = 30;
    private static final double KM_PER_DEGREE = 111.2;

    /** O distrito postal: "Dublin 8", "Dublin 6W". */
    private static final Pattern POSTAL_DISTRICT = Pattern.compile("\\s+\\d{1,2}[A-Za-z]?$");

    /** O nome digitado, para o cadastro de quem só tem o bairro no endereço. */
    private final String typed;
    /** Os nomes aceitos (o digitado e os do Google) e o estado digitado. */
    private final Set<String> names;
    private final String region;
    /** Só nos países do bairro: quem está dentro é da cidade. */
    private final Bounds area;

    private CityMatch(String typed, Set<String> names, String region, Bounds area) {
        this.typed = typed;
        this.names = names;
        this.region = region;
        this.area = area;
    }

    static CityMatch of(String city, String region) {
        return new CityMatch(city, normalized(List.of(city)), region, null);
    }

    /** Aceita também os nomes que o Google dá à cidade ("Turim" → "Torino"). */
    CityMatch withNames(Collection<String> more) {
        return new CityMatch(typed, Stream.concat(names.stream(), normalized(more).stream())
                .collect(Collectors.toUnmodifiableSet()), region, area);
    }

    /**
     * Onde o endereço só traz o bairro, a área da cidade sai da 1ª página: em volta de quem tem o
     * nome dela no endereço ("Perth", "Brisbane City") ou, sem ninguém, de todos. Pela mediana: um
     * lugar perdido em outro estado não puxa o centro. Nos outros países não muda nada.
     */
    CityMatch withSuburbs(String countryCode, List<PlacesResponse.Place> firstPage) {
        if (!SUBURB_COUNTRIES.contains(countryCode)) {
            return this;
        }
        List<PlacesResponse.Place> located = firstPage.stream().filter(p -> p.location() != null).toList();
        List<PlacesResponse.Place> named = located.stream().filter(p -> isCentre(citiesOf(p))).toList();
        List<PlacesResponse.Place> around = named.isEmpty() ? located : named;
        if (around.isEmpty()) {
            return this;
        }
        double lat = median(around, p -> p.location().latitude());
        double lng = median(around, p -> p.location().longitude());
        double latSide = SUBURB_KM / KM_PER_DEGREE;
        double lngSide = latSide / Math.cos(Math.toRadians(lat));
        return within(countryCode, new Bounds(lat - latSide, lng - lngSide, lat + latSide, lng + lngSide));
    }

    /** A mesma regra do bairro quando a área da cidade já é conhecida (busca em grade). */
    CityMatch within(String countryCode, Bounds city) {
        return SUBURB_COUNTRIES.contains(countryCode) ? new CityMatch(typed, names, region, city) : this;
    }

    private static Set<String> normalized(Collection<String> names) {
        return names.stream().map(PlainText::normalize).filter(n -> !n.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** O bairro do centro leva o nome da cidade: "Perth" ou "Brisbane City". */
    private boolean isCentre(List<String> placeCities) {
        return placeCities.stream().map(PlainText::normalize)
                .anyMatch(c -> names.contains(c) || c.endsWith(" city") && names.contains(c.substring(0, c.length() - 5)));
    }

    private static double median(List<PlacesResponse.Place> places, ToDoubleFunction<PlacesResponse.Place> value) {
        double[] sorted = places.stream().mapToDouble(value).sorted().toArray();
        return sorted[sorted.length / 2];
    }

    private boolean has(String placeCity) {
        return names.contains(PlainText.normalize(placeCity))
                || names.contains(PlainText.normalize(withoutDistrict(placeCity)));
    }

    private static String withoutDistrict(String placeCity) {
        return POSTAL_DISTRICT.matcher(placeCity.trim()).replaceFirst("");
    }

    private boolean inArea(PlacesResponse.Location where) {
        return area != null && where != null
                && where.latitude() >= area.south() && where.latitude() <= area.north()
                && where.longitude() >= area.west() && where.longitude() <= area.east();
    }

    /** É da cidade, pelo nome ou pela localização (sem olhar o estado); sem cidade no endereço, não diz nada. */
    boolean matches(PlacesResponse.Place place) {
        return citiesOf(place).stream().anyMatch(this::has) || inArea(place.location());
    }

    boolean outside(PlacesResponse.Place place, String placeRegion) {
        if (citiesOf(place).isEmpty() || names.isEmpty()) {
            return false;
        }
        return !matches(place) || otherState(region, placeRegion);
    }

    /**
     * O nome para o cadastro: o que bateu com a busca, sem o distrito postal; onde o endereço só tem
     * o bairro, a cidade digitada; sem nenhum, o primeiro.
     */
    String cityOf(PlacesResponse.Place place) {
        List<String> cities = citiesOf(place);
        return cities.stream().filter(this::has).findFirst()
                .map(city -> names.contains(PlainText.normalize(city)) ? city : withoutDistrict(city))
                .orElseGet(() -> inArea(place.location()) ? capitalized(typed)
                        : cities.isEmpty() ? null : cities.getFirst());
    }

    /** "brisbane" → "Brisbane": o nome digitado vai para o cadastro e para a vitrine. */
    private static String capitalized(String city) {
        String trimmed = city.trim().replaceAll("\\s+", " ");
        return trimmed.equals(trimmed.toLowerCase(Locale.ROOT))
                ? Pattern.compile("(^|[ -])(\\p{L})").matcher(trimmed)
                        .replaceAll(m -> m.group(1) + m.group(2).toUpperCase(Locale.ROOT))
                : trimmed;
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

    /** Só sigla com sigla do mesmo tamanho: "SC" × "PR", "QLD" × "NSW"; "Rio" não é a sigla de "RJ". */
    private static boolean otherState(String typed, String place) {
        return isCode(typed) && isCode(place) && typed.trim().length() == place.trim().length()
                && !typed.trim().equalsIgnoreCase(place.trim());
    }

    private static boolean isCode(String region) {
        return region != null && region.trim().matches("[A-Za-z]{2,3}");
    }
}
