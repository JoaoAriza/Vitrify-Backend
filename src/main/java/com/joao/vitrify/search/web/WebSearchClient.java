package com.joao.vitrify.search.web;

import com.joao.vitrify.search.quota.MapsQuota;
import com.joao.vitrify.search.web.WebPresence.Page;
import java.io.IOException;
import java.io.InputStream;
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
 * Busca na web pela Tavily ({@code POST /search}): o que o bloco "Resultados da web" do Maps mostra
 * e a API do Google não entrega. A Custom Search do Google está fechada para clientes novos, e ler a
 * página do Google por robô é contra os termos dele.
 *
 * <p>Uma busca "basic" custa 1 crédito; o plano grátis dá 1.000 por mês, sem cartão. Cada tentativa
 * passa antes pela trava de cota. Só saem daqui o nome do negócio e a cidade; a chave nunca vai para
 * log nem para mensagem de erro.
 */
@Component
public class WebSearchClient {

    static final int MAX_RESULTS = 10;
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(30);
    /** 10 páginas em texto: nunca chega perto disto; é só para uma resposta absurda não encher a memória. */
    static final int MAX_BODY_BYTES = 8 * 1024 * 1024;
    static final int MAX_PAGE_CHARS = 200_000;

    private static final Logger log = LoggerFactory.getLogger(WebSearchClient.class);

    /** Erro com uma mensagem que dá para mostrar na tela. */
    public static class WebSearchException extends RuntimeException {

        private final boolean onlyThisQuery;

        WebSearchException(String message, boolean onlyThisQuery) {
            super(message, null, false, false);
            this.onlyThisQuery = onlyThisQuery;
        }

        /** A Tavily recusou esta pergunta; a próxima pode dar certo. Senão (chave, créditos, rede), pare. */
        public boolean onlyThisQuery() {
            return onlyThisQuery;
        }
    }

    private record Response(int status, String body) {
    }

    private record SearchResponse(List<Result> results) {
    }

    private record Result(String title, String url, String content, String raw_content) {

        private Page toPage() {
            String text = (content == null ? "" : content) + "\n" + (raw_content == null ? "" : raw_content);
            return new Page(url, title == null ? "" : title,
                    text.length() > MAX_PAGE_CHARS ? text.substring(0, MAX_PAGE_CHARS) : text);
        }
    }

    private final RestClient http;
    private final JsonMapper json;
    private final MapsQuota quota;
    private final String apiKey;
    private final Duration retryDelay;

    WebSearchClient(MapsQuota quota,
                    @Value("${app.web-search.base-url:https://api.tavily.com}") String baseUrl,
                    @Value("${app.web-search.api-key:}") String apiKey,
                    @Value("${app.web-search.retry-delay:3s}") Duration retryDelay) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(READ_TIMEOUT);
        this.http = RestClient.builder().requestFactory(factory).baseUrl(baseUrl).build();
        this.json = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        this.quota = quota;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.retryDelay = retryDelay;
    }

    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    /**
     * @param country o nome do país em inglês, em minúsculas ("ireland"), para dar preferência aos
     *                sites de lá; null = não informar
     * @return os resultados, na ordem da busca. Sem cota: ApiException 409 do MapsQuota, sem chamar.
     */
    public List<Page> search(String query, String country, UUID searchId) {
        boolean retried = false;
        while (true) {
            UUID usageId = quota.reserve(MapsQuota.Sku.WEB_SEARCH, searchId, null);
            Response response = call(query, country);
            List<Page> pages = response.status() == 200 ? parse(response.body()) : null;
            quota.record(usageId, response.status(), pages == null ? null : pages.size());
            if (pages != null) {
                return pages;
            }
            int status = response.status();
            if (!retried && (status == 429 || status == 434 || status >= 500 || status == 0)) {
                retried = true;
                sleep();
                continue;
            }
            throw describe(status);
        }
    }

    private Response call(String query, String country) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", query);
        body.put("topic", "general");
        body.put("search_depth", "basic");
        body.put("max_results", MAX_RESULTS);
        // A página inteira, com os links: é lá que estão o telefone e o perfil do rodapé.
        body.put("include_raw_content", "markdown");
        if (country != null) {
            body.put("country", country);
        }
        try {
            return http.post()
                    .uri("/search")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + apiKey)
                    .body(body)
                    .exchange((req, res) -> new Response(res.getStatusCode().value(), read(res.getBody())));
        } catch (ResourceAccessException e) {
            log.warn("Verificação na web: sem resposta da Tavily ({})", e.getClass().getSimpleName());
            return new Response(0, "");
        }
    }

    private static String read(InputStream body) throws IOException {
        return new String(body.readNBytes(MAX_BODY_BYTES), StandardCharsets.UTF_8);
    }

    private List<Page> parse(String body) {
        try {
            SearchResponse response = json.readValue(body, SearchResponse.class);
            return response.results() == null ? List.of()
                    : response.results().stream().filter(r -> r != null && r.url() != null).map(Result::toPage).toList();
        } catch (RuntimeException e) {
            throw new WebSearchException("Resposta da Tavily em formato inesperado.", true);
        }
    }

    private static WebSearchException describe(int status) {
        return switch (status) {
            case 0 -> new WebSearchException("Sem resposta da Tavily (rede fora do ar?).", false);
            case 400, 422 -> new WebSearchException("A Tavily recusou a pergunta (HTTP " + status + ").", true);
            case 401, 403 -> new WebSearchException(
                    "A Tavily recusou a chave: confira a TAVILY_API_KEY no .env do backend e reinicie.", false);
            case 432, 433 -> new WebSearchException(
                    "Os créditos da Tavily acabaram neste mês. Eles voltam no próximo.", false);
            case 429, 434 -> new WebSearchException(
                    "A Tavily limitou as consultas mesmo depois de tentar de novo. Tente daqui a pouco.", false);
            default -> new WebSearchException("Erro da Tavily (HTTP " + status + "). Tente daqui a pouco.", false);
        };
    }

    private void sleep() {
        try {
            Thread.sleep(retryDelay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WebSearchException("Verificação interrompida.", false);
        }
    }
}
