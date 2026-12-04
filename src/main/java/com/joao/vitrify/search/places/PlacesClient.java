package com.joao.vitrify.search.places;

import com.joao.vitrify.search.grid.GridPlanner;
import com.joao.vitrify.search.quota.MapsQuota;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Text Search do Places API (New) — HANDOFF §4.2:
 * {@code POST /v1/places:searchText} com X-Goog-Api-Key e o field mask fixo abaixo.
 *
 * <p>Cada tentativa passa antes pela trava de cota ({@link MapsQuota#reserve}). Retry com
 * backoff exponencial em 429/5xx (até 3 repetições); pageToken recusado com INVALID_ARGUMENT:
 * espera 2 s e tenta mais uma vez. A chave nunca vai para log nem para mensagem de erro.
 */
@Component
public class PlacesClient {

    /**
     * Field mask do SKU Text Search Enterprise (1.000/mês grátis, depois US$ 35/1.000).
     * PROIBIDO acrescentar places.reviews (Enterprise + Atmosphere) ou places.photos (SKU Photos;
     * e foto do Google não vai na vitrine). Nunca chamar Place Details por lead.
     */
    public static final String FIELD_MASK = "places.id,places.displayName,places.formattedAddress,"
            + "places.addressComponents,places.primaryType,places.businessStatus,"
            + "places.internationalPhoneNumber,places.websiteUri,places.rating,places.userRatingCount,"
            + "places.regularOpeningHours,places.googleMapsUri,places.location,nextPageToken";

    public static final int PAGE_SIZE = 20;
    static final int MAX_RETRIES = 3;
    /** Sem timeout, uma resposta que nunca chega seguraria a busca em RUNNING para sempre. */
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

    private static final Logger log = LoggerFactory.getLogger(PlacesClient.class);

    /** O corpo da requisição; pageToken null na primeira página. */
    public record TextSearch(String textQuery, String includedType, String languageCode, String regionCode,
                             String pageToken, GridPlanner.Bounds rectangle) {

        public TextSearch(String textQuery, String includedType, String languageCode, String regionCode,
                          String pageToken) {
            this(textQuery, includedType, languageCode, regionCode, pageToken, null);
        }

        Map<String, Object> body() {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("textQuery", textQuery);
            if (includedType != null) {
                body.put("includedType", includedType);
                body.put("strictTypeFiltering", true);
            }
            body.put("languageCode", languageCode);
            body.put("regionCode", regionCode);
            if (rectangle != null) {
                // Busca em grade (fase 8): só dentro da célula. Vai igual em todas as páginas.
                body.put("locationRestriction", Map.of("rectangle", Map.of(
                        "low", Map.of("latitude", rectangle.south(), "longitude", rectangle.west()),
                        "high", Map.of("latitude", rectangle.north(), "longitude", rectangle.east()))));
            }
            body.put("pageSize", PAGE_SIZE);
            if (pageToken != null) {
                body.put("pageToken", pageToken);
            }
            return body;
        }

        public TextSearch withPageToken(String token) {
            return new TextSearch(textQuery, includedType, languageCode, regionCode, token, rectangle);
        }

        public TextSearch within(GridPlanner.Bounds cell) {
            return new TextSearch(textQuery, includedType, languageCode, regionCode, null, cell);
        }
    }

    /** Erro do Google (ou da rede) já com uma mensagem que dá para mostrar na tela. */
    public static class PlacesException extends RuntimeException {

        private final int status;

        public PlacesException(int status, String message) {
            super(message);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }

    private record Response(int status, String body) {
    }

    private final RestClient http;
    private final JsonMapper json;
    private final MapsQuota quota;
    private final String apiKey;
    private final Duration retryBaseDelay;
    private final Duration pageTokenRetryDelay;

    PlacesClient(MapsQuota quota,
                 @Value("${app.places.base-url:https://places.googleapis.com}") String baseUrl,
                 @Value("${app.places.api-key:}") String apiKey,
                 @Value("${app.places.retry-base-delay:1s}") Duration retryBaseDelay,
                 @Value("${app.places.page-token-retry-delay:2s}") Duration pageTokenRetryDelay) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(READ_TIMEOUT);
        this.http = RestClient.builder().requestFactory(factory).baseUrl(baseUrl).build();
        // Campos novos na resposta do Google não podem quebrar a busca.
        this.json = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        this.quota = quota;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.retryBaseDelay = retryBaseDelay;
        this.pageTokenRetryDelay = pageTokenRetryDelay;
    }

    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    /** Uma página (até 20 lugares). Sem cota: ApiException 409 do MapsQuota, sem chamar o Google. */
    public PlacesResponse searchText(TextSearch request, UUID searchId) {
        return searchText(request, searchId, null);
    }

    /** Com searchBudget: o teto da busca em grade, conferido antes de cada chamada (e dos retries). */
    public PlacesResponse searchText(TextSearch request, UUID searchId, Integer searchBudget) {
        boolean pageTokenRetried = false;
        int retries = 0;
        while (true) {
            UUID usageId = quota.reserve(MapsQuota.Sku.TEXT_SEARCH_ENTERPRISE, searchId, searchBudget);
            Response response = call(request);
            PlacesResponse parsed = response.status() == 200 ? parse(response.body()) : null;
            quota.record(usageId, response.status(), parsed == null ? null : parsed.places().size());
            if (parsed != null) {
                return parsed;
            }
            if (request.pageToken() != null && response.status() == 400 && !pageTokenRetried
                    && "INVALID_ARGUMENT".equals(errorStatus(response.body()))) {
                // O token da próxima página às vezes ainda não "valeu" no Google: espera e tenta 1 vez.
                pageTokenRetried = true;
                sleep(pageTokenRetryDelay);
                continue;
            }
            if ((response.status() == 429 || response.status() >= 500 || response.status() == 0)
                    && retries < MAX_RETRIES) {
                sleep(retryBaseDelay.multipliedBy(1L << retries));
                retries++;
                continue;
            }
            throw new PlacesException(response.status(), describe(response));
        }
    }

    /**
     * Place Details (New) de um lugar: as comodidades da aba "Sobre" e a nota. Uma chamada (e
     * uma nova tentativa em 429/5xx/rede), com a trava de cota do SKU de detalhes.
     */
    public PlaceDetails details(String placeId, UUID searchId) {
        int retries = 0;
        while (true) {
            UUID usageId = quota.reserve(MapsQuota.Sku.PLACE_DETAILS_ATMOSPHERE, searchId, null);
            Response response = callDetails(placeId);
            PlaceDetails parsed = response.status() == 200 ? parseDetails(response.body()) : null;
            quota.record(usageId, response.status(), parsed == null ? null : 1);
            if (parsed != null) {
                return parsed;
            }
            if ((response.status() == 429 || response.status() >= 500 || response.status() == 0) && retries < 1) {
                sleep(retryBaseDelay);
                retries++;
                continue;
            }
            throw new PlacesException(response.status(), describe(response));
        }
    }

    private Response callDetails(String placeId) {
        try {
            return http.get()
                    .uri("/v1/places/{id}", placeId)
                    .header("X-Goog-Api-Key", apiKey)
                    .header("X-Goog-FieldMask", PlaceDetails.FIELD_MASK)
                    .exchange((req, res) -> new Response(res.getStatusCode().value(),
                            new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8)));
        } catch (ResourceAccessException e) {
            log.warn("Places: sem resposta do Google nos detalhes ({})", e.getClass().getSimpleName());
            return new Response(0, "");
        }
    }

    private PlaceDetails parseDetails(String body) {
        try {
            return json.readValue(body, PlaceDetails.class);
        } catch (RuntimeException e) {
            throw new PlacesException(200, "Resposta do Google em formato inesperado.");
        }
    }

    private Response call(TextSearch request) {
        try {
            return http.post()
                    .uri("/v1/places:searchText")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Goog-Api-Key", apiKey)
                    .header("X-Goog-FieldMask", FIELD_MASK)
                    .body(request.body())
                    .exchange((req, res) -> new Response(res.getStatusCode().value(),
                            new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8)));
        } catch (ResourceAccessException e) {
            log.warn("Places: sem resposta do Google ({})", e.getClass().getSimpleName());
            return new Response(0, "");
        }
    }

    private PlacesResponse parse(String body) {
        try {
            PlacesResponse parsed = json.readValue(body, PlacesResponse.class);
            return parsed.places() == null ? new PlacesResponse(List.of(), parsed.nextPageToken()) : parsed;
        } catch (RuntimeException e) {
            throw new PlacesException(200, "Resposta do Google em formato inesperado.");
        }
    }

    private String errorStatus(String body) {
        try {
            return json.readTree(body).path("error").path("status").asString(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String describe(Response response) {
        if (response.status() == 0) {
            return "Sem resposta do Google (rede fora do ar?).";
        }
        String message = null;
        try {
            message = json.readTree(response.body()).path("error").path("message").asString(null);
        } catch (RuntimeException e) {
            // corpo não é JSON: fica só o status
        }
        String hint = switch (response.status()) {
            case 400 -> "Requisição recusada pelo Google";
            case 401, 403 -> "O Google recusou a chave (confira a GOOGLE_MAPS_API_KEY e se a Places API (New) está ativa)";
            case 429 -> "O Google limitou as requisições (429) mesmo depois de tentar de novo";
            default -> "Erro do Google";
        };
        return hint + " — HTTP " + response.status() + (message == null ? "." : ": " + message);
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PlacesException(0, "Busca interrompida.");
        }
    }

}
