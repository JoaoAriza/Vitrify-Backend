package com.joao.vitrify.report;

import com.joao.vitrify.showcase.TemplateCode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;

/**
 * Filtros globais dos relatórios (HANDOFF §4.7): período (datas no meu fuso, inclusivas),
 * país, cidade, categoria, modelo de vitrine (o que foi no primeiro contato) e busca de origem.
 * Tudo opcional: vazio = sem filtro.
 */
public record ReportFilters(LocalDate from, LocalDate to, String country, String city, String category,
                            TemplateCode template, UUID searchId) {

    public static ReportFilters of(LocalDate from, LocalDate to, String country, String city, String category,
                                   String template, UUID searchId) {
        return new ReportFilters(from, to, blank(country) == null ? null : country.trim().toUpperCase(Locale.ROOT),
                blank(city), blank(category), blank(template) == null ? null : TemplateCode.fromCode(template.trim()),
                searchId);
    }

    Instant start(ZoneId zone) {
        return from == null ? null : from.atStartOfDay(zone).toInstant();
    }

    /** Fim exclusivo: o dia "to" entra inteiro. */
    Instant end(ZoneId zone) {
        return to == null ? null : to.plusDays(1).atStartOfDay(zone).toInstant();
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
