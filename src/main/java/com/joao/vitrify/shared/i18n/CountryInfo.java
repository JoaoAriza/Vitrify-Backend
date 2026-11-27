package com.joao.vitrify.shared.i18n;

import java.util.List;

/**
 * País para os selects e para os padrões do cadastro.
 *
 * @param mapped           true se o país está em country_locale (idioma/moeda/fuso conhecidos)
 * @param defaultLocale    idioma padrão; para país não mapeado, o fallback das configurações
 * @param currency         nulo se o país não está mapeado
 * @param defaultTimeZone  nulo se o país não está mapeado
 * @param singleTimeZone   o país tem um fuso só (o padrão basta)
 */
public record CountryInfo(
        String code,
        String name,
        boolean mapped,
        String defaultLocale,
        List<String> altLocales,
        String currency,
        String defaultTimeZone,
        boolean singleTimeZone) {
}
