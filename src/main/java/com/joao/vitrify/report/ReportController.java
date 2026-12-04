package com.joao.vitrify.report;

import com.joao.vitrify.shared.error.ApiException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Relatórios (HANDOFF §4.7 e §6). Todos aceitam os filtros globais:
 * ?from=2026-11-01&to=2026-11-30&country=BR&city=Maringá&category=Padaria&template=moderno&searchId=…
 *
 * GET /api/reports/summary | /funnel | /by-dimension?dim=country|city|category|template|message | /refusal-reasons
 * GET /api/reports/timeseries?granularity=week|month | /send-timing | /maps-usage | /queue
 * GET /api/reports/export.csv?type=clientes|envios|resultados
 */
@RestController
@RequestMapping("/api/reports")
class ReportController {

    /** Os filtros, como chegam na URL. */
    record Params(@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                  String country, String city, String category, String template, UUID searchId) {

        ReportFilters filters() {
            if (from != null && to != null && from.isAfter(to)) {
                throw ApiException.invalidFields(Map.of("from", "O início não pode ser depois do fim."));
            }
            try {
                return ReportFilters.of(from, to, country, city, category, template, searchId);
            } catch (IllegalArgumentException e) {
                throw ApiException.invalidFields(Map.of("template", "Modelo inválido (classico, moderno ou minimal)."));
            }
        }
    }

    private final ReportService reports;
    private final CsvExporter csv;

    ReportController(ReportService reports, CsvExporter csv) {
        this.reports = reports;
        this.csv = csv;
    }

    @GetMapping("/summary")
    ReportDtos.Summary summary(@ModelAttribute Params params) {
        return reports.summary(params.filters());
    }

    @GetMapping("/funnel")
    List<ReportDtos.FunnelStep> funnel(@ModelAttribute Params params) {
        return reports.funnel(params.filters());
    }

    @GetMapping("/by-dimension")
    List<ReportDtos.DimensionRow> byDimension(@ModelAttribute Params params, @RequestParam String dim) {
        return reports.byDimension(params.filters(), enumOf(ReportService.Dimension.class, dim, "dim",
                "Use country, city, category, template ou message."));
    }

    @GetMapping("/refusal-reasons")
    List<ReportDtos.Count> refusalReasons(@ModelAttribute Params params) {
        return reports.refusalReasons(params.filters());
    }

    @GetMapping("/timeseries")
    List<ReportDtos.TimePoint> timeseries(@ModelAttribute Params params,
                                          @RequestParam(defaultValue = "week") String granularity) {
        return reports.timeseries(params.filters(), enumOf(ReportService.Granularity.class, granularity,
                "granularity", "Use week ou month."));
    }

    @GetMapping("/send-timing")
    ReportDtos.SendTiming sendTiming(@ModelAttribute Params params) {
        return reports.sendTiming(params.filters());
    }

    @GetMapping("/maps-usage")
    List<ReportDtos.UsageMonth> mapsUsage(@RequestParam(defaultValue = "12") int months) {
        return reports.mapsUsage(Math.clamp(months, 1, 36));
    }

    @GetMapping("/queue")
    ReportDtos.QueueReport queue(@ModelAttribute Params params) {
        return reports.queue(params.filters());
    }

    @GetMapping("/export.csv")
    ResponseEntity<byte[]> export(@RequestParam(defaultValue = "clientes") String type) throws IOException {
        CsvExporter.Type kind = enumOf(CsvExporter.Type.class, type, "type", "Use clientes, envios ou resultados.");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        csv.write(kind, body);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("vitrify-" + kind.name() + ".csv").build().toString())
                .body(body.toByteArray());
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, String value, String field, String hint) {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw ApiException.invalidFields(Map.of(field, hint));
        }
    }
}
