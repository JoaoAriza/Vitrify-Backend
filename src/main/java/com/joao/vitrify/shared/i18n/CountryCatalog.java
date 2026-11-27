package com.joao.vitrify.shared.i18n;

import java.sql.Array;
import java.sql.SQLException;
import java.text.Collator;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Todos os países ISO 3166-1 (nome em pt-BR) + os dados de country_locale (seed V2).
 *
 * <p>country_locale é dado de referência que só muda por migração: carrega uma vez, na
 * primeira consulta (no construtor não dá — o Flyway pode ainda não ter rodado).
 */
@Service
public class CountryCatalog {

    private static final Locale PT_BR = Locale.of("pt", "BR");
    private static final Set<String> ISO_CODES = Locale.getISOCountries(Locale.IsoCountryCode.PART1_ALPHA2);

    private final JdbcClient jdbc;
    private volatile Map<String, Row> rows;

    public CountryCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private record Row(String code, String defaultLocale, List<String> altLocales, String currency,
                       String defaultTimeZone, boolean singleTimeZone) {
    }

    public static boolean isIsoCode(String code) {
        return code != null && ISO_CODES.contains(code.toUpperCase(Locale.ROOT));
    }

    /** Todos os países, ordenados pelo nome em português. */
    public List<CountryInfo> all() {
        String fallback = fallbackLocale();
        Collator collator = Collator.getInstance(PT_BR);
        return ISO_CODES.stream()
                .map(code -> toInfo(code, fallback))
                .sorted(Comparator.comparing(CountryInfo::name, collator))
                .toList();
    }

    public Optional<CountryInfo> find(String code) {
        if (!isIsoCode(code)) {
            return Optional.empty();
        }
        return Optional.of(toInfo(code.toUpperCase(Locale.ROOT), fallbackLocale()));
    }

    /** Idioma padrão do país; país fora de country_locale usa o fallback das configurações. */
    public String defaultLocale(String countryCode) {
        return find(countryCode).map(CountryInfo::defaultLocale).orElseGet(this::fallbackLocale);
    }

    private CountryInfo toInfo(String code, String fallbackLocale) {
        String name = Locale.of("", code).getDisplayCountry(PT_BR);
        Row row = rows().get(code);
        if (row == null) {
            return new CountryInfo(code, name, false, fallbackLocale, List.of(), null, null, false);
        }
        return new CountryInfo(code, name, true, row.defaultLocale(), row.altLocales(), row.currency(),
                row.defaultTimeZone(), row.singleTimeZone());
    }

    private String fallbackLocale() {
        return jdbc.sql("select fallback_locale from app_settings where id = 1")
                .query(String.class)
                .optional()
                .orElse("en");
    }

    private Map<String, Row> rows() {
        Map<String, Row> loaded = rows;
        if (loaded == null) {
            loaded = jdbc.sql("""
                            select country_code, default_locale, alt_locales, currency,
                                   default_time_zone, single_time_zone
                            from country_locale""")
                    .query((rs, n) -> new Row(
                            rs.getString("country_code").trim(),
                            rs.getString("default_locale"),
                            toList(rs.getArray("alt_locales")),
                            rs.getString("currency").trim(),
                            rs.getString("default_time_zone"),
                            rs.getBoolean("single_time_zone")))
                    .list()
                    .stream()
                    .collect(Collectors.toUnmodifiableMap(Row::code, Function.identity()));
            rows = loaded;
        }
        return loaded;
    }

    private static List<String> toList(Array array) throws SQLException {
        return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
    }
}
