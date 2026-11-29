package com.joao.vitrify.search.quota;

import com.joao.vitrify.settings.SettingsService;
import com.joao.vitrify.shared.error.ApiException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trava de cota do Google (HANDOFF §1 regra 3 e §4.2): ANTES de toda chamada, conta o mês por
 * SKU e reserva a chamada em api_usage_log; no limite, bloqueia sem chamar. O alerta de
 * orçamento do Google só avisa — a trava de verdade é esta.
 *
 * <p>Reservar antes (e não registrar depois) fecha a corrida de duas buscas ao mesmo tempo:
 * a contagem e a reserva acontecem sob um lock do Postgres. Toda chamada feita conta, mesmo
 * as que deram erro ou foram repetidas pelo retry.
 */
@Service
public class MapsQuota {

    public static final String API = "places.searchText";
    public static final String SKU_TEXT_SEARCH_ENTERPRISE = "TEXT_SEARCH_ENTERPRISE";
    /** Cota grátis do SKU Text Search Enterprise (Google Maps Platform, 11/2026). */
    public static final int FREE_TIER = 1_000;
    /** US$ por requisição depois da cota grátis (US$ 35 / 1.000). */
    public static final double USD_PER_REQUEST = 0.035;

    /**
     * O mês de cobrança do Google vira no horário do Pacífico. Contar por ele é o lado seguro:
     * se o Google virar antes (UTC), aqui só se segura a cota por algumas horas a mais.
     */
    public static final ZoneId BILLING_ZONE = ZoneId.of("America/Los_Angeles");

    private static final long LOCK_KEY = 0x5649_5452_4d41_5053L; // "VITRMAPS"
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM/yyyy", Locale.of("pt", "BR"));

    /** Uso do mês para a tela e para a checagem. */
    public record Usage(YearMonth month, long used, int limit, int hardLimit, Instant resetsAt) {

        public boolean blocked() {
            return used >= limit;
        }

        public long remaining() {
            return Math.max(0, limit - used);
        }

        public double estimatedCostUsd() {
            return costUsd(used);
        }
    }

    private final JdbcClient jdbc;
    private final SettingsService settings;
    private final Clock clock;
    private final int hardLimit;

    MapsQuota(JdbcClient jdbc, SettingsService settings, Clock clock,
              @Value("${app.places.monthly-limit-enterprise:900}") int hardLimit) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.clock = clock;
        this.hardLimit = hardLimit;
    }

    @Transactional(readOnly = true)
    public Usage usage() {
        Instant now = clock.instant();
        YearMonth month = YearMonth.from(now.atZone(BILLING_ZONE));
        return new Usage(month, countSince(monthStart(month)), limit(), hardLimit,
                month.plusMonths(1).atDay(1).atStartOfDay(BILLING_ZONE).toInstant());
    }

    /** 409 com o motivo se o mês já chegou no limite (checagem antes de criar a busca). */
    public void requireAvailable() {
        Usage usage = usage();
        if (usage.blocked()) {
            throw exceeded(usage);
        }
    }

    /**
     * Reserva uma chamada (transação própria, já gravada quando volta). Sem cota: 409 e nada é
     * gravado — a chamada ao Google não acontece.
     *
     * @return o id da linha em api_usage_log, para {@link #record} depois da resposta
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID reserve(UUID searchId) {
        jdbc.sql("select 1 from (select pg_advisory_xact_lock(:key)) as locked")
                .param("key", LOCK_KEY)
                .query(Integer.class)
                .single();
        Usage usage = usage();
        if (usage.blocked()) {
            throw exceeded(usage);
        }
        return jdbc.sql("""
                        insert into api_usage_log (called_at, api, sku, search_id)
                        values (:at, :api, :sku, :search) returning id""")
                .param("at", Timestamp.from(clock.instant()))
                .param("api", API)
                .param("sku", SKU_TEXT_SEARCH_ENTERPRISE)
                .param("search", searchId)
                .query(UUID.class)
                .single();
    }

    /** O que a chamada reservada devolveu (status HTTP e quantos lugares vieram). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(UUID usageId, int httpStatus, Integer resultsCount) {
        jdbc.sql("update api_usage_log set http_status = :status, results_count = :results where id = :id")
                .param("status", httpStatus)
                .param("results", new SqlParameterValue(Types.INTEGER, resultsCount))
                .param("id", usageId)
                .update();
    }

    /** Custo estimado do mês em US$, em centavos (sem a sujeira do ponto flutuante). */
    public static double costUsd(long requests) {
        return Math.round(Math.max(0, requests - FREE_TIER) * USD_PER_REQUEST * 100) / 100.0;
    }

    /** Limite em vigor: o das Configurações, nunca acima do teto do .env (MAPS_MONTHLY_LIMIT_ENTERPRISE). */
    public int limit() {
        return Math.min(settings.get().getMapsMonthlyLimitEnterprise(), hardLimit);
    }

    public int hardLimit() {
        return hardLimit;
    }

    private long countSince(Instant start) {
        return jdbc.sql("select count(*) from api_usage_log where sku = :sku and called_at >= :start")
                .param("sku", SKU_TEXT_SEARCH_ENTERPRISE)
                .param("start", Timestamp.from(start))
                .query(Long.class)
                .single();
    }

    private static Instant monthStart(YearMonth month) {
        return month.atDay(1).atStartOfDay(BILLING_ZONE).toInstant();
    }

    private static ApiException exceeded(Usage usage) {
        return new ApiException(HttpStatus.CONFLICT, "Limite local de " + usage.limit()
                + " requisições de busca do Google em " + MONTH.format(usage.month()) + " atingido ("
                + usage.used() + " usadas). Libera no próximo mês — ou suba o limite em Configurações "
                + "(teto do .env: " + usage.hardLimit() + ").");
    }
}
