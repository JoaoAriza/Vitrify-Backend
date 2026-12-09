package com.joao.vitrify.report;

import com.joao.vitrify.search.quota.MapsQuota;
import com.joao.vitrify.settings.SettingsService;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Relatórios (HANDOFF §4.7). As taxas usam a COORTE do primeiro contato: dos clientes que
 * receberam o primeiro contato no período (e passam nos filtros), quantos responderam,
 * aceitaram a amostra e fecharam — não importa quando. Volumes (buscas, leads, cadastros,
 * vitrines) contam o que aconteceu no período. Datas e horas no fuso do dono.
 */
@Service
public class ReportService {

    /** Um cliente da coorte: o primeiro contato e o que veio depois. */
    record Lead(UUID clientId, String country, String city, String category, UUID searchId, Instant sentAt,
                String template, String firstContactMode, Instant respondedAt, Instant acceptedAt, Instant closedAt,
                String lastResult, String refusalReason) {

        boolean responded() {
            return respondedAt != null;
        }

        boolean accepted() {
            return acceptedAt != null;
        }

        boolean closed() {
            return closedAt != null;
        }

        boolean refused() {
            return "RECUSOU".equals(lastResult);
        }
    }

    private final JdbcClient jdbc;
    private final SettingsService settings;
    private final Clock clock;

    ReportService(JdbcClient jdbc, SettingsService settings, Clock clock) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.clock = clock;
    }

    ZoneId zone() {
        return settings.get().ownerZone();
    }

    // ── KPIs e funil ────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public ReportDtos.Summary summary(ReportFilters f) {
        List<Lead> cohort = cohort(f);
        long sent = cohort.size();
        long responded = cohort.stream().filter(Lead::responded).count();
        long accepted = cohort.stream().filter(Lead::accepted).count();
        long closed = cohort.stream().filter(Lead::closed).count();
        long refused = cohort.stream().filter(Lead::refused).count();
        Set<UUID> inCohort = cohort.stream().map(Lead::clientId).collect(Collectors.toSet());
        Volumes volumes = volumes(f);
        return new ReportDtos.Summary(volumes.searches(), volumes.leadsFound(), volumes.registered(),
                volumes.showcases(), sent, responded, rate(responded, sent), accepted, rate(accepted, sent), closed,
                rate(closed, sent), refused,
                sold(inCohort), monthly(inCohort),
                average(cohort, Lead::respondedAt, Duration.ofHours(1)),
                average(cohort, Lead::closedAt, Duration.ofDays(1)));
    }

    /**
     * Criação vendida. Fechar de novo no mesmo nível corrige o valor; fechar em outro nível é uma
     * venda a mais e soma. Fechamento sem nível (os antigos) conta como nível 1.
     */
    private List<ReportDtos.Money> sold(Set<UUID> inCohort) {
        return totals(inCohort, """
                select distinct on (o.client_id, coalesce(o.tier, 1)) o.client_id, o.deal_value, o.currency
                from outcome o
                where o.result = 'FECHADO'
                order by o.client_id, coalesce(o.tier, 1), o.decided_at desc""");
    }

    /** Mensalidade de agora: a do último fechamento que a informou (0 = deixou de ter). */
    private List<ReportDtos.Money> monthly(Set<UUID> inCohort) {
        return totals(inCohort, """
                select distinct on (o.client_id) o.client_id, o.monthly_value, o.currency
                from outcome o
                where o.result = 'FECHADO' and o.monthly_value is not null
                order by o.client_id, o.decided_at desc""");
    }

    /** Soma por moeda; a consulta devolve cliente, valor e moeda. */
    private List<ReportDtos.Money> totals(Set<UUID> inCohort, String sql) {
        Map<String, BigDecimal> byCurrency = new TreeMap<>();
        jdbc.sql(sql).query(rs -> {
            BigDecimal value = rs.getBigDecimal(2);
            if (value != null && value.signum() > 0 && inCohort.contains(rs.getObject(1, UUID.class))) {
                byCurrency.merge(rs.getString(3) == null ? "BRL" : rs.getString(3), value, BigDecimal::add);
            }
        });
        return byCurrency.entrySet().stream().map(e -> new ReportDtos.Money(e.getKey(), e.getValue())).toList();
    }

    @Transactional(readOnly = true)
    public List<ReportDtos.FunnelStep> funnel(ReportFilters f) {
        List<Lead> cohort = cohort(f);
        Volumes v = volumes(f);
        return List.of(
                new ReportDtos.FunnelStep("ENCONTRADOS", "Encontrados", v.leadsFound()),
                new ReportDtos.FunnelStep("CADASTRADOS", "Cadastrados", v.registered()),
                new ReportDtos.FunnelStep("VITRINE", "Com vitrine", v.clientsWithShowcase()),
                new ReportDtos.FunnelStep("ENVIADOS", "Primeiro contato", cohort.size()),
                new ReportDtos.FunnelStep("RESPONDERAM", "Responderam", cohort.stream().filter(Lead::responded).count()),
                new ReportDtos.FunnelStep("ACEITARAM", "Aceitaram a amostra", cohort.stream().filter(Lead::accepted).count()),
                new ReportDtos.FunnelStep("FECHARAM", "Fecharam", cohort.stream().filter(Lead::closed).count()));
    }

    // ── Por dimensão, recusas, série temporal, quando abordar ───────────────

    /**
     * message = de que jeito saiu o primeiro contato: "IMAGEM" (texto + imagem), "TEXTO" (só texto)
     * ou "VIDEO" (texto + vídeo).
     */
    public enum Dimension { country, city, category, template, message }

    @Transactional(readOnly = true)
    public List<ReportDtos.DimensionRow> byDimension(ReportFilters f, Dimension dim) {
        Function<Lead, String> key = switch (dim) {
            case country -> Lead::country;
            case city -> lead -> lead.city() == null ? "—" : lead.city().trim();
            case category -> lead -> lead.category() == null ? "—" : lead.category().trim();
            case template -> lead -> lead.template() == null ? "—" : lead.template();
            case message -> Lead::firstContactMode;
        };
        Map<String, List<Lead>> groups = cohort(f).stream()
                .collect(Collectors.groupingBy(lead -> normalizeKey(key.apply(lead)), LinkedHashMap::new,
                        Collectors.toList()));
        return groups.entrySet().stream()
                .map(e -> {
                    List<Lead> leads = e.getValue();
                    String label = key.apply(leads.getFirst());
                    long sent = leads.size();
                    long responded = leads.stream().filter(Lead::responded).count();
                    long accepted = leads.stream().filter(Lead::accepted).count();
                    long closed = leads.stream().filter(Lead::closed).count();
                    long refused = leads.stream().filter(Lead::refused).count();
                    return new ReportDtos.DimensionRow(label, sent, responded, accepted, closed, refused,
                            rate(responded, sent), rate(accepted, sent), rate(closed, sent));
                })
                .sorted(Comparator.comparingLong(ReportDtos.DimensionRow::sent).reversed()
                        .thenComparing(ReportDtos.DimensionRow::key))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ReportDtos.Count> refusalReasons(ReportFilters f) {
        Map<String, Long> counts = cohort(f).stream()
                .filter(Lead::refused)
                .collect(Collectors.groupingBy(lead -> lead.refusalReason() == null ? "OUTRO" : lead.refusalReason(),
                        TreeMap::new, Collectors.counting()));
        return counts.entrySet().stream()
                .map(e -> new ReportDtos.Count(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingLong(ReportDtos.Count::count).reversed())
                .toList();
    }

    public enum Granularity { week, month }

    /** Enviados (pela data do primeiro contato) × aceitos (pela data do aceite), por semana ou mês. */
    @Transactional(readOnly = true)
    public List<ReportDtos.TimePoint> timeseries(ReportFilters f, Granularity granularity) {
        ZoneId zone = zone();
        TreeMap<LocalDate, long[]> buckets = new TreeMap<>();
        for (Lead lead : cohort(f)) {
            buckets.computeIfAbsent(bucket(lead.sentAt(), zone, granularity), k -> new long[2])[0]++;
            if (lead.accepted()) {
                buckets.computeIfAbsent(bucket(lead.acceptedAt(), zone, granularity), k -> new long[2])[1]++;
            }
        }
        if (buckets.isEmpty()) {
            return List.of();
        }
        // Sem buracos: semana/mês sem nada aparece com zero.
        List<ReportDtos.TimePoint> points = new ArrayList<>();
        for (LocalDate d = buckets.firstKey(); !d.isAfter(buckets.lastKey());
             d = granularity == Granularity.week ? d.plusWeeks(1) : d.plusMonths(1)) {
            long[] values = buckets.getOrDefault(d, new long[2]);
            points.add(new ReportDtos.TimePoint(d, values[0], values[1]));
        }
        return points;
    }

    /** Taxa de resposta por dia da semana e hora do envio (no meu fuso): quando abordar. */
    @Transactional(readOnly = true)
    public ReportDtos.SendTiming sendTiming(ReportFilters f) {
        ZoneId zone = zone();
        long[][] byDay = new long[7][2];
        long[][] byHour = new long[24][2];
        for (Lead lead : cohort(f)) {
            ZonedDateTime at = lead.sentAt().atZone(zone);
            int day = at.getDayOfWeek().getValue() - 1;
            byDay[day][0]++;
            byHour[at.getHour()][0]++;
            if (lead.responded()) {
                byDay[day][1]++;
                byHour[at.getHour()][1]++;
            }
        }
        List<ReportDtos.TimingRow> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            days.add(new ReportDtos.TimingRow(DayOfWeek.of(i + 1).name().substring(0, 3), byDay[i][0], byDay[i][1],
                    rate(byDay[i][1], byDay[i][0])));
        }
        List<ReportDtos.TimingRow> hours = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            hours.add(new ReportDtos.TimingRow("%02d".formatted(h), byHour[h][0], byHour[h][1],
                    rate(byHour[h][1], byHour[h][0])));
        }
        return new ReportDtos.SendTiming(days, hours);
    }

    // ── Google e Fila do dia ────────────────────────────────────────────────

    /** Requisições por SKU e mês (horário do Pacífico, o mês do Google) × cota grátis. */
    @Transactional(readOnly = true)
    public List<ReportDtos.UsageMonth> mapsUsage(int months) {
        YearMonth current = YearMonth.from(clock.instant().atZone(MapsQuota.BILLING_ZONE));
        YearMonth first = current.minusMonths(months - 1L);
        Map<YearMonth, Long> counts = new TreeMap<>();
        jdbc.sql("""
                        select to_char(called_at at time zone 'America/Los_Angeles', 'YYYY-MM') as month, count(*)
                        from api_usage_log
                        where sku = :sku and called_at >= :start
                        group by 1""")
                .param("sku", MapsQuota.SKU_TEXT_SEARCH_ENTERPRISE)
                .param("start", Timestamp.from(first.atDay(1).atStartOfDay(MapsQuota.BILLING_ZONE).toInstant()))
                .query((rs, n) -> counts.put(YearMonth.parse(rs.getString(1)), rs.getLong(2)))
                .list();
        List<ReportDtos.UsageMonth> result = new ArrayList<>();
        for (YearMonth m = first; !m.isAfter(current); m = m.plusMonths(1)) {
            long used = counts.getOrDefault(m, 0L);
            result.add(new ReportDtos.UsageMonth(m.toString(), MapsQuota.SKU_TEXT_SEARCH_ENTERPRISE, used,
                    MapsQuota.FREE_TIER, MapsQuota.costUsd(used)));
        }
        return result;
    }

    /** Por dia: selecionados × enviados × pulados × adiados, limite e freio; e liberação → envio. */
    @Transactional(readOnly = true)
    public ReportDtos.QueueReport queue(ReportFilters f) {
        ZoneId zone = zone();
        LocalDate to = f.to() != null ? f.to() : clock.instant().atZone(zone).toLocalDate();
        LocalDate from = f.from() != null ? f.from() : to.minusDays(29);
        List<ReportDtos.QueueDay> days = jdbc.sql("""
                        select q.queue_date, q.cap_applied, q.brake_active,
                               count(i.id) as selected,
                               count(i.id) filter (where i.status = 'ENVIADO') as sent,
                               count(i.id) filter (where i.status = 'PULADO') as skipped,
                               count(i.id) filter (where i.status = 'ADIADO') as postponed
                        from daily_queue q left join daily_queue_item i on i.queue_id = q.id
                        where q.queue_date between :from and :to
                        group by q.id order by q.queue_date""")
                .param("from", from)
                .param("to", to)
                .query((rs, n) -> new ReportDtos.QueueDay(rs.getObject("queue_date", LocalDate.class),
                        rs.getLong("selected"), rs.getLong("sent"), rs.getLong("skipped"), rs.getLong("postponed"),
                        rs.getInt("cap_applied"), rs.getBoolean("brake_active")))
                .list();
        // Sem envio no período o avg é NULL: a lista tem 1 elemento nulo (findFirst() daria
        // NullPointerException — era o 500 dos Relatórios com a fila sem envios).
        List<Double> avg = jdbc.sql("""
                        select avg(extract(epoch from (i.sent_at - i.released_at)) / 60.0)
                        from daily_queue_item i join daily_queue q on q.id = i.queue_id
                        where i.sent_at is not null and i.released_at is not null
                          and q.queue_date between :from and :to""")
                .param("from", from)
                .param("to", to)
                .query((rs, n) -> rs.getObject(1) == null ? null : rs.getDouble(1))
                .list();
        Double avgMinutes = avg.isEmpty() ? null : avg.getFirst();
        long brakeDays = days.stream().filter(ReportDtos.QueueDay::brakeActive).count();
        return new ReportDtos.QueueReport(from, to, days, brakeDays,
                avgMinutes == null ? null : Math.round(avgMinutes * 10) / 10.0);
    }

    // ── Coorte e volumes ────────────────────────────────────────────────────

    /**
     * Os clientes cujo primeiro contato caiu no período, com os filtros. Fica de fora quem
     * terminou em "WhatsApp não disponível": a mensagem não chegou, então não entra nas taxas.
     */
    List<Lead> cohort(ReportFilters f) {
        ZoneId zone = zone();
        StringBuilder where = new StringBuilder(" where last.result is distinct from 'SEM_WHATSAPP'");
        Map<String, Object> params = new LinkedHashMap<>();
        if (f.start(zone) != null) {
            where.append(" and fc.sent_at >= :start");
            params.put("start", Timestamp.from(f.start(zone)));
        }
        if (f.end(zone) != null) {
            where.append(" and fc.sent_at < :end");
            params.put("end", Timestamp.from(f.end(zone)));
        }
        clientFilters(f, "c", where, params);
        if (f.template() != null) {
            where.append(" and fc.template_code = :template");
            params.put("template", f.template().code());
        }
        JdbcClient.StatementSpec spec = jdbc.sql("""
                with fc as (
                    select distinct on (a.client_id) a.client_id, a.sent_at, a.first_contact_mode, s.template_code
                    from contact_attempt a left join showcase s on s.id = a.showcase_id
                    where a.kind = 'AMOSTRA' and not a.undone
                    order by a.client_id, a.sent_at
                )
                select c.id, c.country_code, c.city, c.category, c.search_id, fc.sent_at, fc.template_code, fc.first_contact_mode,
                       (select min(x.at) from (
                            select e.at from client_event e where e.client_id = c.id and e.kind = 'RESPONDEU'
                            union all
                            select o.decided_at from outcome o
                            where o.client_id = c.id and o.result in ('AMOSTRA_ACEITA', 'FECHADO', 'RECUSOU')
                        ) x) as responded_at,
                       (select min(o.decided_at) from outcome o
                         where o.client_id = c.id and o.result in ('AMOSTRA_ACEITA', 'FECHADO')) as accepted_at,
                       (select min(o.decided_at) from outcome o
                         where o.client_id = c.id and o.result = 'FECHADO') as closed_at,
                       last.result as last_result, last.refusal_reason
                from client c
                join fc on fc.client_id = c.id
                left join lateral (
                    select o.result, o.refusal_reason from outcome o
                    where o.client_id = c.id and o.result <> 'SEM_RESPOSTA'
                    order by o.decided_at desc limit 1) last on true""" + where);
        for (var e : params.entrySet()) {
            spec = spec.param(e.getKey(), e.getValue());
        }
        return spec.query(ReportService::lead).list();
    }

    private record Volumes(long searches, long leadsFound, long registered, long showcases, long clientsWithShowcase) {
    }

    private Volumes volumes(ReportFilters f) {
        ZoneId zone = zone();
        // Buscas e leads encontrados (results_count fica mesmo depois da retenção de 30 dias).
        StringBuilder searchWhere = new StringBuilder(" where true");
        Map<String, Object> searchParams = new LinkedHashMap<>();
        period(f, zone, "s.created_at", searchWhere, searchParams);
        if (f.country() != null) {
            searchWhere.append(" and s.country_code = :country");
            searchParams.put("country", f.country());
        }
        if (f.city() != null) {
            searchWhere.append(" and lower(s.city) = lower(:city)");
            searchParams.put("city", f.city());
        }
        if (f.category() != null) {
            searchWhere.append(" and lower(s.category_label) = lower(:category)");
            searchParams.put("category", f.category());
        }
        if (f.searchId() != null) {
            searchWhere.append(" and s.id = :search");
            searchParams.put("search", f.searchId());
        }
        long[] searchCounts = query("select count(*), coalesce(sum(s.results_count), 0) from search s" + searchWhere,
                searchParams, rs -> new long[] {rs.getLong(1), rs.getLong(2)});

        StringBuilder clientWhere = new StringBuilder(" where true");
        Map<String, Object> clientParams = new LinkedHashMap<>();
        period(f, zone, "c.created_at", clientWhere, clientParams);
        clientFilters(f, "c", clientWhere, clientParams);
        long registered = query("select count(*) from client c" + clientWhere, clientParams, rs -> rs.getLong(1));

        StringBuilder showcaseWhere = new StringBuilder(" where true");
        Map<String, Object> showcaseParams = new LinkedHashMap<>();
        period(f, zone, "s.created_at", showcaseWhere, showcaseParams);
        clientFilters(f, "c", showcaseWhere, showcaseParams);
        long[] showcases = query("""
                        select count(distinct (s.client_id, s.version)), count(distinct s.client_id)
                        from showcase s join client c on c.id = s.client_id""" + showcaseWhere,
                showcaseParams, rs -> new long[] {rs.getLong(1), rs.getLong(2)});
        return new Volumes(searchCounts[0], searchCounts[1], registered, showcases[0], showcases[1]);
    }

    private static void period(ReportFilters f, ZoneId zone, String column, StringBuilder where,
                               Map<String, Object> params) {
        if (f.start(zone) != null) {
            where.append(" and ").append(column).append(" >= :start");
            params.put("start", Timestamp.from(f.start(zone)));
        }
        if (f.end(zone) != null) {
            where.append(" and ").append(column).append(" < :end");
            params.put("end", Timestamp.from(f.end(zone)));
        }
    }

    private static void clientFilters(ReportFilters f, String alias, StringBuilder where, Map<String, Object> params) {
        if (f.country() != null) {
            where.append(" and ").append(alias).append(".country_code = :country");
            params.put("country", f.country());
        }
        if (f.city() != null) {
            where.append(" and lower(").append(alias).append(".city) = lower(:city)");
            params.put("city", f.city());
        }
        if (f.category() != null) {
            where.append(" and lower(").append(alias).append(".category) = lower(:category)");
            params.put("category", f.category());
        }
        if (f.searchId() != null) {
            where.append(" and ").append(alias).append(".search_id = :search");
            params.put("search", f.searchId());
        }
    }

    private interface Row<T> {
        T map(ResultSet rs) throws SQLException;
    }

    private <T> T query(String sql, Map<String, Object> params, Row<T> row) {
        JdbcClient.StatementSpec spec = jdbc.sql(sql);
        for (var e : params.entrySet()) {
            spec = spec.param(e.getKey(), e.getValue());
        }
        return spec.query((rs, n) -> row.map(rs)).single();
    }

    private static Lead lead(ResultSet rs, int n) throws SQLException {
        return new Lead(rs.getObject("id", UUID.class), rs.getString("country_code"), rs.getString("city"),
                rs.getString("category"), rs.getObject("search_id", UUID.class), instant(rs, "sent_at"),
                rs.getString("template_code"), rs.getString("first_contact_mode"), instant(rs, "responded_at"),
                instant(rs, "accepted_at"), instant(rs, "closed_at"), rs.getString("last_result"),
                rs.getString("refusal_reason"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }

    // ── Apoio ───────────────────────────────────────────────────────────────

    /** Percentual com 1 casa (null quando não há base). */
    static Double rate(long part, long total) {
        return total == 0 ? null : Math.round(part * 1000.0 / total) / 10.0;
    }

    /** Média do primeiro contato até o evento, na unidade pedida (1 casa). */
    private static Double average(List<Lead> cohort, Function<Lead, Instant> event, Duration unit) {
        List<Long> gaps = cohort.stream()
                .filter(lead -> event.apply(lead) != null && !event.apply(lead).isBefore(lead.sentAt()))
                .map(lead -> Duration.between(lead.sentAt(), event.apply(lead)).toSeconds())
                .toList();
        if (gaps.isEmpty()) {
            return null;
        }
        double avgSeconds = gaps.stream().mapToLong(Long::longValue).average().orElse(0);
        return Math.round(avgSeconds / unit.toSeconds() * 10) / 10.0;
    }

    private static LocalDate bucket(Instant at, ZoneId zone, Granularity granularity) {
        LocalDate day = at.atZone(zone).toLocalDate();
        return granularity == Granularity.week
                ? day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                : day.withDayOfMonth(1);
    }

    private static String normalizeKey(String key) {
        return key.trim().toLowerCase(Locale.ROOT);
    }
}
