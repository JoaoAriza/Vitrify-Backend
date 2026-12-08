package com.joao.vitrify.search.web;

import com.joao.vitrify.search.quota.MapsQuota;
import com.joao.vitrify.search.web.WebPresence.Page;
import com.joao.vitrify.search.web.WebSearchClient.WebSearchException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Busca na web pela Exa ({@code POST /search}), a reserva da Tavily: entra quando a Tavily diz que os
 * créditos do mês acabaram ou quando ela chega ao limite local (quem decide é o {@link WebSearchClient}).
 *
 * <p>A busca "lite" custa US$ 4 a cada 1.000 com até 10 resultados (cada resultado a mais, US$ 1 a cada
 * 1.000). O plano grátis dá US$ 10 por mês, sem cartão: acabou, a Exa recusa com 402 e não cobra. Os
 * trechos ("highlights") fazem o papel do resumo da Tavily: é neles que se procura o telefone e a cidade.
 * Como na Tavily, só saem daqui o nome do negócio e a cidade, e a chave nunca vai para log nem para
 * mensagem de erro.
 */
@Component
class ExaClient {

    /** Até 10 cabem no preço da busca; cada um a mais custa um quarto de busca. */
    static final int DEFAULT_RESULTS = 10;
    /** Tamanho do trecho de cada página: o bastante para um telefone e uma cidade. */
    static final int HIGHLIGHT_CHARS = 500;

    private static final Logger log = LoggerFactory.getLogger(ExaClient.class);

    private record Response(int status, String body) {
    }

    private record SearchResponse(List<Result> results) {
    }

    private record Result(String title, String url, List<String> highlights, String text) {

        private Page toPage() {
            String excerpt = highlights == null ? ""
                    : String.join(" … ", highlights.stream().filter(Objects::nonNull).toList());
            if (excerpt.isBlank() && text != null) {
                excerpt = text;
            }
            return new Page(url, title == null ? "" : title, excerpt);
        }
    }

    private final RestClient http;
    private final JsonMapper json;
    private final MapsQuota quota;
    private final String apiKey;
    private final Duration retryDelay;
    private final int numResults;

    ExaClient(MapsQuota quota,
              @Value("${app.exa.base-url:https://api.exa.ai}") String baseUrl,
              @Value("${app.exa.api-key:}") String apiKey,
              @Value("${app.exa.retry-delay:3s}") Duration retryDelay,
              @Value("${app.exa.num-results:" + DEFAULT_RESULTS + "}") int numResults) {
        this.http = WebSearchClient.restClient(baseUrl, TavilyClient.CONNECT_TIMEOUT, TavilyClient.READ_TIMEOUT);
        this.json = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        this.quota = quota;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.retryDelay = retryDelay;
        this.numResults = Math.clamp(numResults, 1, 100);
    }

    boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    /**
     * @param countryCode o país (ISO, "IE") para dar preferência aos sites de lá; null = não informar
     * @return os resultados, na ordem da busca. Sem cota: ApiException 409 do MapsQuota, sem chamar.
     */
    List<Page> search(String query, String countryCode, UUID searchId) {
        boolean retried = false;
        while (true) {
            UUID usageId = quota.reserve(MapsQuota.Sku.WEB_SEARCH_EXA, searchId, null);
            Response response = call(query, countryCode);
            List<Page> pages = response.status() == 200 ? parse(response.body()) : null;
            quota.record(usageId, response.status(), pages == null ? null : pages.size());
            if (pages != null) {
                return pages;
            }
            int status = response.status();
            if (!retried && (status == 429 || status >= 500 || status == 0)) {
                retried = true;
                WebSearchClient.pause(retryDelay);
                continue;
            }
            throw describe(status);
        }
    }

    private Response call(String query, String countryCode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", query);
        body.put("type", "lite");
        body.put("numResults", numResults);
        if (countryCode != null) {
            body.put("userLocation", countryCode);
        }
        body.put("contents", Map.of("highlights", Map.of("maxCharacters", HIGHLIGHT_CHARS)));
        try {
            return http.post()
                    .uri("/search")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("x-api-key", apiKey)
                    .body(body)
                    .exchange((req, res) -> new Response(res.getStatusCode().value(),
                            TavilyClient.read(res.getBody())));
        } catch (ResourceAccessException e) {
            log.warn("Verificação na web: sem resposta da Exa ({})", e.getClass().getSimpleName());
            return new Response(0, "");
        }
    }

    private List<Page> parse(String body) {
        try {
            SearchResponse response = json.readValue(body, SearchResponse.class);
            return response.results() == null ? List.of()
                    : response.results().stream().filter(r -> r != null && r.url() != null).map(Result::toPage).toList();
        } catch (RuntimeException e) {
            throw new WebSearchException("Resposta da Exa em formato inesperado.", true);
        }
    }

    private static WebSearchException describe(int status) {
        return switch (status) {
            case 0 -> new WebSearchException("Sem resposta da Exa (rede fora do ar?).", false);
            case 400, 422 -> new WebSearchException("A Exa recusou a pergunta (HTTP " + status + ").", true);
            case 401, 403 -> new WebSearchException(
                    "A Exa recusou a chave: confira a EXA_API_KEY no .env do backend e reinicie.", false);
            case 402 -> WebSearchException.outOfCredits(
                    "Os créditos da Exa acabaram neste mês. Eles voltam no dia 1º.");
            case 429 -> new WebSearchException(
                    "A Exa limitou as consultas mesmo depois de tentar de novo. Tente daqui a pouco.", false);
            default -> new WebSearchException("Erro da Exa (HTTP " + status + "). Tente daqui a pouco.", false);
        };
    }
}
