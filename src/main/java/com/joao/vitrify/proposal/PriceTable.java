package com.joao.vitrify.proposal;

import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.i18n.CountryCatalog;
import com.joao.vitrify.shared.i18n.CountryInfo;
import java.math.BigDecimal;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Preço de cada nível por país (V14, da planilha do dono), editável em Configurações. É uma
 * faixa de referência: a proposta começa pelo mínimo e o dono ajusta o valor de cada cliente.
 */
@Service
public class PriceTable {

    static final BigDecimal MAX = new BigDecimal("9999999999.99");

    /** Faixa de um nível, na moeda do país: criação (pagamento único) e mensalidade. */
    public record Price(int tier, BigDecimal setupMin, BigDecimal setupMax, BigDecimal monthlyMin,
                        BigDecimal monthlyMax) {
    }

    /** @param currency a moeda em que se cobra ali (na Argentina, dólar) */
    public record CountryPrices(String countryCode, String countryName, String currency, List<Price> prices) {

        public Optional<Price> price(int tier) {
            return prices.stream().filter(p -> p.tier() == tier).findFirst();
        }
    }

    public record PricesInput(String currency, List<Price> prices) {
    }

    private record Row(String country, String currency, Price price) {
    }

    private final JdbcClient jdbc;
    private final CountryCatalog countries;

    PriceTable(JdbcClient jdbc, CountryCatalog countries) {
        this.jdbc = jdbc;
        this.countries = countries;
    }

    /** Os países que têm preço, em ordem alfabética (nome em português). */
    @Transactional(readOnly = true)
    public List<CountryPrices> all() {
        Map<String, List<Row>> byCountry = new LinkedHashMap<>();
        for (Row row : rows(null)) {
            byCountry.computeIfAbsent(row.country(), c -> new ArrayList<>()).add(row);
        }
        Collator collator = Collator.getInstance(Locale.of("pt", "BR"));
        return byCountry.entrySet().stream()
                .map(e -> toPrices(e.getKey(), e.getValue()))
                .sorted(Comparator.comparing(CountryPrices::countryName, collator))
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<CountryPrices> find(String countryCode) {
        List<Row> rows = rows(countryCode);
        return rows.isEmpty() ? Optional.empty() : Optional.of(toPrices(countryCode, rows));
    }

    /** Troca a tabela inteira do país. Nível que não veio fica sem preço. */
    @Transactional
    public CountryPrices save(String countryCode, PricesInput input) {
        String code = countryCode.toUpperCase(Locale.ROOT);
        if (!CountryCatalog.isIsoCode(code)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "País não encontrado.");
        }
        Map<String, String> errors = new LinkedHashMap<>();
        String currency = currency(input.currency(), errors);
        List<Price> prices = input.prices() == null ? List.of() : input.prices();
        if (prices.isEmpty()) {
            errors.put("prices", "Preencha o preço de pelo menos um nível.");
        }
        Set<Integer> seen = new HashSet<>();
        for (Price price : prices) {
            String problem = problem(price, seen);
            if (problem != null) {
                errors.putIfAbsent("tier" + price.tier(), problem);
            }
        }
        if (!errors.isEmpty()) {
            throw ApiException.invalidFields(errors);
        }
        jdbc.sql("delete from tier_price where country_code = :country").param("country", code).update();
        for (Price price : prices) {
            jdbc.sql("""
                            insert into tier_price (country_code, tier, currency, setup_min, setup_max,
                                                    monthly_min, monthly_max)
                            values (:country, :tier, :currency, :setupMin, :setupMax, :monthlyMin, :monthlyMax)""")
                    .param("country", code)
                    .param("tier", price.tier())
                    .param("currency", currency)
                    .param("setupMin", price.setupMin())
                    .param("setupMax", price.setupMax())
                    .param("monthlyMin", price.monthlyMin())
                    .param("monthlyMax", price.monthlyMax())
                    .update();
        }
        return find(code).orElseThrow();
    }

    private static String problem(Price price, Set<Integer> seen) {
        if (Tier.of(price.tier()).isEmpty()) {
            return "Nível de 1 a 5.";
        }
        if (!seen.add(price.tier())) {
            return "Nível repetido.";
        }
        for (BigDecimal value : new BigDecimal[]{price.setupMin(), price.setupMax(), price.monthlyMin(),
                price.monthlyMax()}) {
            if (value == null) {
                return "Preencha os quatro valores (ou deixe os quatro vazios).";
            }
            if (value.signum() < 0 || value.compareTo(MAX) > 0) {
                return "Valores entre 0 e 9.999.999.999,99.";
            }
        }
        if (price.setupMax().compareTo(price.setupMin()) < 0 || price.monthlyMax().compareTo(price.monthlyMin()) < 0) {
            return "O máximo não pode ser menor que o mínimo.";
        }
        return null;
    }

    private static String currency(String requested, Map<String, String> errors) {
        String code = requested == null ? "" : requested.trim().toUpperCase(Locale.ROOT);
        try {
            return Currency.getInstance(code).getCurrencyCode();
        } catch (IllegalArgumentException e) {
            errors.put("currency", "Moeda inválida (use o código ISO, ex.: BRL, EUR, USD).");
            return null;
        }
    }

    private List<Row> rows(String countryCode) {
        return jdbc.sql("""
                        select country_code, tier, currency, setup_min, setup_max, monthly_min, monthly_max
                        from tier_price
                        where cast(:country as varchar) is null or country_code = :country
                        order by country_code, tier""")
                .param("country", countryCode)
                .query((rs, n) -> new Row(rs.getString("country_code"), rs.getString("currency"),
                        new Price(rs.getInt("tier"), plain(rs.getBigDecimal("setup_min")),
                                plain(rs.getBigDecimal("setup_max")), plain(rs.getBigDecimal("monthly_min")),
                                plain(rs.getBigDecimal("monthly_max")))))
                .list();
    }

    private CountryPrices toPrices(String code, List<Row> rows) {
        return new CountryPrices(code, countries.find(code).map(CountryInfo::name).orElse(code),
                rows.getFirst().currency(), rows.stream().map(Row::price).toList());
    }

    /** 497.00 → 497 (o banco guarda 2 casas; na tela, preço redondo aparece redondo). */
    private static BigDecimal plain(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
