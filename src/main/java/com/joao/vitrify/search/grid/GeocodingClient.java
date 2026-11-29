package com.joao.vitrify.search.grid;

import com.joao.vitrify.search.quota.MapsQuota;
import com.joao.vitrify.shared.error.ApiException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Limites da cidade pelo Geocoding API (SKU Essentials, 10.000/mês grátis) — a base da busca
 * em grade. Cada consulta passa pela trava de cota do Geocoding. O resultado fica em cache por
 * 30 dias (o máximo que os termos permitem para coordenadas): estimar de novo, ou executar a
 * busca depois de estimar, não paga outra consulta.
 */
@Component
public class GeocodingClient {

    /** Coordenadas do Google: no máximo 30 dias (termos, §9). */
    public static final Duration CACHE_TTL = Duration.ofDays(30);

    private static final Logger log = LoggerFactory.getLogger(GeocodingClient.class);

    /** A cidade: o retângulo e como o Google a chamou. fromCache = não gastou consulta agora. */
    public record City(GridPlanner.Bounds bounds, String formattedAddress, boolean fromCache) {
    }

    private final RestClient http;
    private final JsonMapper json = JsonMapper.builder().build();
    private final JdbcClient jdbc;
    private final MapsQuota quota;
    private final Clock clock;
    private final String apiKey;

    GeocodingClient(JdbcClient jdbc, MapsQuota quota, Clock clock,
                    @Value("${app.geocoding.base-url:https://maps.googleapis.com}") String baseUrl,
                    @Value("${app.places.api-key:}") String apiKey) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.http = RestClient.builder().requestFactory(factory).baseUrl(baseUrl).build();
        this.jdbc = jdbc;
        this.quota = quota;
        this.clock = clock;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    /**
     * O retângulo da cidade: do cache, se ainda vale; senão uma consulta ao Geocoding (que conta
     * na cota do mês). 409 com o motivo se o Google não achar a cidade ou recusar a chave.
     */
    public City city(String countryCode, String region, String city, String language, UUID searchId) {
        String key = cacheKey(countryCode, region, city);
        Optional<City> cached = cached(key);
        if (cached.isPresent()) {
            return cached.get();
        }
        String address = region == null ? city : city + ", " + region;
        UUID usageId = quota.reserve(MapsQuota.Sku.GEOCODING_ESSENTIALS, searchId, null);
        int status = 0;
        String body;
        try {
            Object[] response = http.get()
                    .uri(uri -> uri.path("/maps/api/geocode/json")
                            .queryParam("address", address)
                            .queryParam("components", "country:" + countryCode)
                            .queryParam("language", language)
                            .queryParam("key", apiKey)
                            .build())
                    .exchange((req, res) -> new Object[] {res.getStatusCode().value(),
                            new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8)});
            status = (int) response[0];
            body = (String) response[1];
        } catch (ResourceAccessException e) {
            quota.record(usageId, 0, null);
            log.warn("Geocoding: sem resposta do Google ({})", e.getClass().getSimpleName());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Sem resposta do Google ao localizar a cidade.");
        }
        JsonNode root = status == 200 ? json.readTree(body) : null;
        String googleStatus = root == null ? "HTTP_" + status : root.path("status").asString("");
        quota.record(usageId, status, "OK".equals(googleStatus) ? root.path("results").size() : 0);
        if (!"OK".equals(googleStatus)) {
            throw new ApiException(HttpStatus.CONFLICT, describe(googleStatus, root));
        }
        JsonNode first = root.path("results").get(0);
        JsonNode box = first.path("geometry").has("bounds") ? first.path("geometry").path("bounds")
                : first.path("geometry").path("viewport");
        GridPlanner.Bounds bounds = new GridPlanner.Bounds(
                box.path("southwest").path("lat").asDouble(), box.path("southwest").path("lng").asDouble(),
                box.path("northeast").path("lat").asDouble(), box.path("northeast").path("lng").asDouble());
        String formatted = first.path("formatted_address").asString(null);
        save(key, formatted, bounds);
        return new City(bounds, formatted, false);
    }

    /** Retenção: coordenadas com mais de 30 dias saem (a retenção dos resultados chama junto). */
    public int purgeExpired() {
        return jdbc.sql("delete from geocode_cache where expires_at < :now")
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    static String cacheKey(String countryCode, String region, String city) {
        return (countryCode + "|" + (region == null ? "" : region.trim()) + "|" + city.trim()).toLowerCase(Locale.ROOT);
    }

    private Optional<City> cached(String key) {
        return jdbc.sql("""
                        select formatted_address, south, west, north, east from geocode_cache
                        where query_key = :key and expires_at > :now""")
                .param("key", key)
                .param("now", Timestamp.from(clock.instant()))
                .query((rs, n) -> new City(new GridPlanner.Bounds(rs.getDouble("south"), rs.getDouble("west"),
                        rs.getDouble("north"), rs.getDouble("east")), rs.getString("formatted_address"), true))
                .optional();
    }

    private void save(String key, String formatted, GridPlanner.Bounds b) {
        Instant now = clock.instant();
        jdbc.sql("""
                        insert into geocode_cache (query_key, formatted_address, south, west, north, east, fetched_at, expires_at)
                        values (:key, :formatted, :south, :west, :north, :east, :now, :expires)
                        on conflict (query_key) do update set formatted_address = excluded.formatted_address,
                            south = excluded.south, west = excluded.west, north = excluded.north, east = excluded.east,
                            fetched_at = excluded.fetched_at, expires_at = excluded.expires_at""")
                .param("key", key)
                .param("formatted", formatted)
                .param("south", b.south())
                .param("west", b.west())
                .param("north", b.north())
                .param("east", b.east())
                .param("now", Timestamp.from(now))
                .param("expires", Timestamp.from(now.plus(CACHE_TTL)))
                .update();
    }

    private static String describe(String status, JsonNode root) {
        String message = root == null ? null : root.path("error_message").asString(null);
        String text = switch (status) {
            case "ZERO_RESULTS" -> "O Google não encontrou esta cidade. Confira o nome e o estado.";
            case "REQUEST_DENIED", "OVER_DAILY_LIMIT" ->
                    "O Google recusou a chave no Geocoding (habilite a Geocoding API na chave do .env)";
            case "OVER_QUERY_LIMIT" -> "O Google limitou as consultas de Geocoding agora; tente de novo em instantes";
            default -> "Erro do Google ao localizar a cidade (" + status + ")";
        };
        return message == null ? text + (text.endsWith(".") ? "" : ".") : text + ": " + message;
    }
}
