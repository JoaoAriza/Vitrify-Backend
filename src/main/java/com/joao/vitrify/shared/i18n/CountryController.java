package com.joao.vitrify.shared.i18n;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class CountryController {

    private final CountryCatalog countries;

    CountryController(CountryCatalog countries) {
        this.countries = countries;
    }

    /** Países ISO 3166-1 com nome em pt-BR e os padrões de idioma/moeda/fuso quando mapeados. */
    @GetMapping("/api/countries")
    List<CountryInfo> list() {
        return countries.all();
    }

    @GetMapping("/api/locales")
    List<String> locales() {
        return SupportedLocales.ALL;
    }
}
