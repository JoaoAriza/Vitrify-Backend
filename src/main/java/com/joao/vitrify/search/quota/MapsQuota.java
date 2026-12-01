package com.joao.vitrify.search.quota;

import com.joao.vitrify.settings.AppSettings;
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
import java.util.function.ToIntFunction;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trava de cota do Google (HANDOFF §1 regra 3 e §4.2): ANTES de toda chamada, conta o mês do
 * SKU e reserva a chamada em api_usage_log; no limite, bloqueia sem chamar. O alerta de
 * orçamento do Google só avisa — a trava de verdade é esta.
 *
 * <p>Reservar antes (e não registrar depois) fecha a corrida de duas buscas ao mesmo tempo:
 * a contagem e a reserva acontecem sob um lock do Postgres. Toda chamada feita conta, mesmo
 * as que deram erro ou foram repetidas pelo retry. A busca em grade (fase 8) ainda tem o seu
 * próprio teto, o que eu confirmei na estimativa.
 */
@Service
public class MapsQuota {

    /** Os SKUs que o app usa, com a cota grátis e o preço depois dela (Google Maps Platform, 11/2026). */
    public enum Sku {
        TEXT_SEARCH_ENTERPRISE("places.searchText", 1_000, 0.035),
        GEOCODING_ESSENTIALS("geocoding", 10_000, 0.005),
        /** Detalhes do lugar na importação (comodidades da aba "Sobre" e nota): 1 por cliente importado. */
        PLACE_DETAILS_ATMOSPHERE("places.details", 1_000, 0.025);

        private final String api;
        private final int freeTier;
        private final double usdPerRequest;

        Sku(String api, int freeTier, double usdPerRequest) {
            this.api = api;
            this.freeTier = freeTier;
            this.usdPerRequest = usdPerRequest;
        }

        public String api() {
            return api;
        }

        public int freeTier() {
            return freeTier;
        }

        /** Custo estimado do mês em US$, em centavos (sem a sujeira do ponto flutuante). */
        public double costUsd(long requests) {
            return Math.round(Math.max(0, requests - freeTier) * usdPerRequest * 100) / 100.0;
        }
    }

    public static final String SKU_TEXT_SEARCH_ENTERPRISE = Sku.TEXT_SEARCH_ENTERPRISE.name();
    public static final int FREE_TIER = Sku.TEXT_SEARCH_ENTERPRISE.freeTier();

    /**
     * O mês de cobrança do Google vira no horário do Pacífico. Contar por ele é o lado seguro:
     * se o Google virar antes (UTC), aqui só se segura a cota por algumas horas a mais.
     */
    public static final ZoneId BILLING_ZONE = ZoneId.of("America/Los_Angeles");

    private static final long LOCK_KEY = 0x5649_5452_4d41_5053L; // "VITRMAPS"
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM/yyyy", Locale.of("pt", "BR"));

    /** Uso do mês de um SKU, para a tela e para a checagem. */
    public record Usage(Sku sku, YearMonth month, long used, int limit, int hardLimit, Instant resetsAt) {

        public boolean blocked() {
            return used >= limit;
        }

        public long remaining() {
            return Math.max(0, limit - used);
        }

        public double estimatedCostUsd() {
            return sku.costUsd(used);
        }
    }

    private final JdbcClient jdbc;
    private final SettingsService settings;
    private final Clock clock;
    private final int hardLimitEnterprise;
    private final int hardLimitEssentials;
    private final int hardLimitDetails;

    MapsQuota(JdbcClient jdbc, SettingsService settings, Clock clock,
              @Value("${app.places.monthly-limit-enterprise:900}") int hardLimitEnterprise,
              @Value("${app.places.monthly-limit-essentials:9000}") int hardLimitEssentials,
              @Value("${app.places.monthly-limit-details:900}") int hardLimitDetails) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.clock = clock;
        this.hardLimitEnterprise = hardLimitEnterprise;
        this.hardLimitEssentials = hardLimitEssentials;
        this.hardLimitDetails = hardLimitDetails;
    }

    @Transactional(readOnly = true)
    public Usage usage() {
        return usage(Sku.TEXT_SEARCH_ENTERPRISE);
    }

    @Transactional(readOnly = true)
    public Usage usage(Sku sku) {
        YearMonth month = YearMonth.from(clock.instant().atZone(BILLING_ZONE));
        return new Usage(sku, month, countSince(sku, month.atDay(1).atStartOfDay(BILLING_ZONE).toInstant()),
                limit(sku), hardLimit(sku), month.plusMonths(1).atDay(1).atStartOfDay(BILLING_ZONE).toInstant());
    }

    /** 409 com o motivo se o mês do Text Search já chegou no limite (antes de criar a busca). */
    public void requireAvailable() {
        requireAvailable(Sku.TEXT_SEARCH_ENTERPRISE);
    }

    public void requireAvailable(Sku sku) {
        Usage usage = usage(sku);
        if (usage.blocked()) {
            throw exceeded(usage);
        }
    }

    /** Text Search, sem teto próprio da busca (busca simples). */
    public UUID reserve(UUID searchId) {
        return reserve(Sku.TEXT_SEARCH_ENTERPRISE, searchId, null);
    }

    /**
     * Reserva uma chamada (transação própria, já gravada quando volta). Sem cota no mês — ou,
     * com searchBudget, sem saldo no teto que eu confirmei para esta busca —: 409 e nada é
     * gravado. A chamada ao Google não acontece.
     *
     * @return o id da linha em api_usage_log, para {@link #record} depois da resposta
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID reserve(Sku sku, UUID searchId, Integer searchBudget) {
        jdbc.sql("select 1 from (select pg_advisory_xact_lock(:key)) as locked")
                .param("key", LOCK_KEY)
                .query(Integer.class)
                .single();
        Usage usage = usage(sku);
        if (usage.blocked()) {
            throw exceeded(usage);
        }
        if (searchBudget != null && searchId != null) {
            long usedBySearch = jdbc.sql("select count(*) from api_usage_log where search_id = :search and sku = :sku")
                    .param("search", searchId)
                    .param("sku", sku.name())
                    .query(Long.class)
                    .single();
            if (usedBySearch >= searchBudget) {
                throw new ApiException(HttpStatus.CONFLICT,
                        "Teto desta busca atingido: as " + searchBudget + " requisições confirmadas na estimativa já foram usadas.");
            }
        }
        return jdbc.sql("""
                        insert into api_usage_log (called_at, api, sku, search_id)
                        values (:at, :api, :sku, :search) returning id""")
                .param("at", Timestamp.from(clock.instant()))
                .param("api", sku.api())
                .param("sku", sku.name())
                .param("search", new SqlParameterValue(Types.OTHER, searchId))
                .query(UUID.class)
                .single();
    }

    /** O que a chamada reservada devolveu (status HTTP e quantos resultados vieram). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(UUID usageId, int httpStatus, Integer resultsCount) {
        jdbc.sql("update api_usage_log set http_status = :status, results_count = :results where id = :id")
                .param("status", httpStatus)
                .param("results", new SqlParameterValue(Types.INTEGER, resultsCount))
                .param("id", usageId)
                .update();
    }

    /** Limite em vigor: o das Configurações, nunca acima do teto do .env. */
    public int limit() {
        return limit(Sku.TEXT_SEARCH_ENTERPRISE);
    }

    public int limit(Sku sku) {
        ToIntFunction<AppSettings> configured = switch (sku) {
            case TEXT_SEARCH_ENTERPRISE -> AppSettings::getMapsMonthlyLimitEnterprise;
            case GEOCODING_ESSENTIALS -> AppSettings::getMapsMonthlyLimitEssentials;
            // Detalhes: só o teto do .env (é 1 por importação; não tem campo em Configurações).
            case PLACE_DETAILS_ATMOSPHERE -> s -> hardLimitDetails;
        };
        return Math.min(configured.applyAsInt(settings.get()), hardLimit(sku));
    }

    public int hardLimit() {
        return hardLimit(Sku.TEXT_SEARCH_ENTERPRISE);
    }

    public int hardLimit(Sku sku) {
        return switch (sku) {
            case TEXT_SEARCH_ENTERPRISE -> hardLimitEnterprise;
            case GEOCODING_ESSENTIALS -> hardLimitEssentials;
            case PLACE_DETAILS_ATMOSPHERE -> hardLimitDetails;
        };
    }

    /** Compatível com a fase 5 (Text Search). */
    public static double costUsd(long requests) {
        return Sku.TEXT_SEARCH_ENTERPRISE.costUsd(requests);
    }

    private long countSince(Sku sku, Instant start) {
        return jdbc.sql("select count(*) from api_usage_log where sku = :sku and called_at >= :start")
                .param("sku", sku.name())
                .param("start", Timestamp.from(start))
                .query(Long.class)
                .single();
    }

    private static ApiException exceeded(Usage usage) {
        String what = switch (usage.sku()) {
            case TEXT_SEARCH_ENTERPRISE -> "requisições de busca";
            case GEOCODING_ESSENTIALS -> "consultas de Geocoding";
            case PLACE_DETAILS_ATMOSPHERE -> "consultas de detalhes (importação)";
        };
        String env = switch (usage.sku()) {
            case TEXT_SEARCH_ENTERPRISE -> "MAPS_MONTHLY_LIMIT_ENTERPRISE";
            case GEOCODING_ESSENTIALS -> "MAPS_MONTHLY_LIMIT_ESSENTIALS";
            case PLACE_DETAILS_ATMOSPHERE -> "MAPS_MONTHLY_LIMIT_DETAILS";
        };
        return new ApiException(HttpStatus.CONFLICT, "Limite local de " + usage.limit() + " " + what
                + " do Google em " + MONTH.format(usage.month()) + " atingido (" + usage.used()
                + " usadas). Libera no próximo mês — ou suba o limite em Configurações (teto do .env, "
                + env + ": " + usage.hardLimit() + ").");
    }
}
