package com.joao.vitrify.proposal;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Locale;

/** Preço escrito como o cliente lê: idioma dele, país dele, sem centavos em valor redondo. */
final class ClientMoney {

    private ClientMoney() {
    }

    /** "R$ 1.590", "£249", "1.590 €", "990 zł", "US$ 150" */
    static String format(BigDecimal value, String currency, String locale, String countryCode) {
        Locale reader = new Locale.Builder()
                .setLanguage(Locale.forLanguageTag(locale).getLanguage())
                .setRegion(countryCode)
                .build();
        NumberFormat format = NumberFormat.getCurrencyInstance(reader);
        format.setCurrency(Currency.getInstance(currency));
        boolean round = value.stripTrailingZeros().scale() <= 0;
        format.setMaximumFractionDigits(round ? 0 : 2);
        format.setMinimumFractionDigits(round ? 0 : 2);
        // Espaço não separável (U+00A0 e U+202F, comuns em moeda) vira espaço normal: no WhatsApp basta.
        return format.format(value).replace('\u00A0', ' ').replace('\u202F', ' ');
    }
}
