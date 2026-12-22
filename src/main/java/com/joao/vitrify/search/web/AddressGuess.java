package com.joao.vitrify.search.web;

import com.joao.vitrify.search.web.BusinessName.Match;
import com.joao.vitrify.shared.i18n.PlainText;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Os endereços que o site de um negócio teria, pelo nome: "Azlan driving school" → azlandrivingschool.com.
 * A busca na web às vezes não mostra um site que existe; tentar o endereço é grátis (a maioria nem existe
 * e acaba na consulta de DNS).
 *
 * <p>Os jeitos de montar o nome e as terminações saíram dos 4.300 negócios do banco (12/2026) em que o
 * Google informa o site: estes seis, nesta ordem, têm o endereço certo de metade deles. Puro, sem rede.
 */
final class AddressGuess {

    /** Cada endereço é uma consulta de DNS; os primeiros são os que mais acertam. */
    static final int MAX = 12;
    /** "ab.ie", "kev.com": endereço curto é sempre de outro. */
    private static final int MIN_LENGTH = 5;

    /** Onde a sigla do país não é a terminação mais usada. Nos outros: ".sigla" e ".com". */
    private static final Map<String, List<String>> ENDINGS = Map.ofEntries(
            Map.entry("GB", List.of("co.uk", "com", "uk")),
            Map.entry("AU", List.of("com.au", "com")),
            Map.entry("NZ", List.of("co.nz", "com", "nz")),
            Map.entry("BR", List.of("com.br", "com")),
            Map.entry("MX", List.of("com", "com.mx", "mx")),
            Map.entry("CO", List.of("com", "com.co", "co")),
            Map.entry("AR", List.of("com.ar", "com")),
            Map.entry("UY", List.of("com.uy", "com")),
            Map.entry("PY", List.of("com.py", "com")),
            Map.entry("PL", List.of("pl", "com", "com.pl")),
            Map.entry("US", List.of("com")));

    /** Como o "&" é dito em cada país; nos outros, "and". */
    private static final Map<String, String> AND = Map.ofEntries(
            Map.entry("BR", "e"), Map.entry("PT", "e"), Map.entry("AO", "e"), Map.entry("MZ", "e"), Map.entry("IT", "e"),
            Map.entry("ES", "y"), Map.entry("MX", "y"), Map.entry("CL", "y"), Map.entry("CO", "y"), Map.entry("AR", "y"),
            Map.entry("PE", "y"), Map.entry("UY", "y"), Map.entry("EC", "y"), Map.entry("BO", "y"), Map.entry("PY", "y"),
            Map.entry("VE", "y"), Map.entry("FR", "et"), Map.entry("BE", "et"), Map.entry("LU", "et"),
            Map.entry("DE", "und"), Map.entry("AT", "und"), Map.entry("CH", "und"), Map.entry("PL", "i"));

    private AddressGuess() {
    }

    /** @return domínios, sem "www." nem "https://", do mais provável para o menos */
    static List<String> hosts(BusinessName name, Collection<String> cities, String countryCode) {
        String country = countryCode == null ? "" : countryCode.toUpperCase(Locale.ROOT);
        List<String> endings = country.isEmpty() ? List.of("com")
                : ENDINGS.getOrDefault(country, List.of(country.toLowerCase(Locale.ROOT), "com"));
        List<String> hosts = new ArrayList<>();
        for (String label : labels(name, cities, AND.getOrDefault(country, "and"))) {
            endings.forEach(ending -> hosts.add(label + "." + ending));
        }
        return hosts.stream().limit(MAX).toList();
    }

    private static Set<String> labels(BusinessName name, Collection<String> cities, String and) {
        List<String> words = without(words(name.main()), BusinessName::isLegalForm);
        List<String> withAnd = without(words(name.main().replaceAll("[&+]", " " + and + " ")), BusinessName::isLegalForm);
        List<String> cityWords = cities.stream().flatMap(city -> words(city).stream()).toList();

        Set<String> labels = new LinkedHashSet<>();
        add(labels, name, "", withAnd);                        // azlandrivingschool
        add(labels, name, "", first(2, words));                // kevmills (driving school liverpool)
        add(labels, name, "", first(1, words));                // costurata (arranjos e costuras)
        add(labels, name, "", first(3, words));
        add(labels, name, "-", first(2, words));               // save-h2o
        add(labels, name, "", without(words, w -> BusinessName.isDroppable(w) || cityWords.contains(w)));
        return labels;
    }

    /** Só se provar alguma coisa: "the.ie" e "dublin.ie" são de qualquer um. */
    private static void add(Set<String> labels, BusinessName name, String separator, List<String> words) {
        String compact = String.join("", words);
        if (compact.length() >= MIN_LENGTH && name.match(compact) != Match.NONE) {
            labels.add(String.join(separator, words));
        }
    }

    /** "S.r.l." é "srl", e não três palavras. */
    private static List<String> words(String text) {
        String joined = text.replaceAll("(?<=\\b\\p{L})\\.(?=\\p{L}\\b)", "");
        return Stream.of(PlainText.slug(joined, 400).split("-")).filter(w -> !w.isEmpty()).toList();
    }

    private static List<String> first(int count, List<String> words) {
        return words.subList(0, Math.min(count, words.size()));
    }

    private static List<String> without(List<String> words, Predicate<String> dropped) {
        return words.stream().filter(dropped.negate()).toList();
    }
}
