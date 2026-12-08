package com.joao.vitrify.search.web;

import com.joao.vitrify.search.quota.MapsQuota;
import com.joao.vitrify.search.quota.MapsQuota.Sku;
import com.joao.vitrify.search.web.WebPresence.Page;
import com.joao.vitrify.shared.error.ApiException;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Busca na web para a verificação de site e redes: a Tavily primeiro (foi ajustada com perguntas de
 * verdade) e a Exa de reserva. A Exa entra quando a Tavily diz que os créditos do mês acabaram ou quando
 * ela chega ao limite local de Configurações; sem a chave da Exa (ou com o limite dela em 0), tudo fica
 * como antes: a Tavily responde e, se recusar, a verificação para e mostra o motivo.
 *
 * <p>Depois de a Tavily dizer que os créditos acabaram, as perguntas vão direto para a Exa por
 * {@link #TAVILY_REST}; passado esse tempo, uma pergunta volta a tentar a Tavily (a recusa não é
 * cobrada), para o mês novo dela não ficar esperando o nosso.
 */
@Component
public class WebSearchClient {

    static final Duration TAVILY_REST = Duration.ofHours(12);

    private static final Logger log = LoggerFactory.getLogger(WebSearchClient.class);

    /** Quem respondeu uma pergunta. */
    public enum Provider { TAVILY, EXA }

    public record Answer(Provider provider, List<Page> pages) {
    }

    /** Erro com uma mensagem que dá para mostrar na tela. */
    public static class WebSearchException extends RuntimeException {

        private final boolean onlyThisQuery;
        private final boolean outOfCredits;

        WebSearchException(String message, boolean onlyThisQuery) {
            this(message, onlyThisQuery, false);
        }

        private WebSearchException(String message, boolean onlyThisQuery, boolean outOfCredits) {
            super(message, null, false, false);
            this.onlyThisQuery = onlyThisQuery;
            this.outOfCredits = outOfCredits;
        }

        /** O serviço recusou porque os créditos do mês acabaram (sem cartão, ele não cobra). */
        static WebSearchException outOfCredits(String message) {
            return new WebSearchException(message, false, true);
        }

        /** O serviço recusou esta pergunta; a próxima pode dar certo. Senão (chave, créditos, rede), pare. */
        public boolean onlyThisQuery() {
            return onlyThisQuery;
        }

        boolean isOutOfCredits() {
            return outOfCredits;
        }
    }

    private final TavilyClient tavily;
    private final ExaClient exa;
    private final MapsQuota quota;
    private final Clock clock;

    WebSearchClient(TavilyClient tavily, ExaClient exa, MapsQuota quota, Clock clock) {
        this.tavily = tavily;
        this.exa = exa;
        this.quota = quota;
        this.clock = clock;
    }

    /** Alguma das chaves está no .env. */
    public boolean isConfigured() {
        return tavily.isConfigured() || exa.isConfigured();
    }

    public boolean isExaConfigured() {
        return exa.isConfigured();
    }

    /** Algum serviço com chave e com limite acima de 0 em Configurações. */
    public boolean isOn() {
        return tavily.isConfigured() && quota.limit(Sku.WEB_SEARCH) > 0
                || exa.isConfigured() && quota.limit(Sku.WEB_SEARCH_EXA) > 0;
    }

    /** Quem responde a próxima pergunta; null = nenhum dos dois tem chave. */
    public Provider next() {
        boolean exaReady = exaReady();
        if (tavily.isConfigured()
                && (!exaReady || !quota.usage(Sku.WEB_SEARCH).blocked() && !tavilyResting())) {
            return Provider.TAVILY; // sem reserva, é a Tavily que diz o motivo (limite ou créditos)
        }
        return exa.isConfigured() ? Provider.EXA : null;
    }

    /** 409 com o motivo se nenhum dos dois tem cota no mês (antes de começar a verificar). */
    public void requireAvailable() {
        if (exaReady()) {
            return;
        }
        quota.requireAvailable(tavily.isConfigured() ? Sku.WEB_SEARCH : Sku.WEB_SEARCH_EXA);
    }

    /**
     * @param countryCode o país (ISO) para dar preferência aos sites de lá, como a Exa pede; null = não informar
     * @param tavilyCountry o mesmo país como a Tavily pede ("ireland"); null = ela não conhece ou não informar
     * @return os resultados e quem os deu. Sem cota em nenhum: ApiException 409 do MapsQuota, sem chamar.
     */
    public Answer search(String query, String countryCode, String tavilyCountry, UUID searchId) {
        Provider provider = next();
        if (provider == null) {
            throw new WebSearchException("Verificação na web sem chave: preencha TAVILY_API_KEY ou EXA_API_KEY no "
                    + ".env do backend e reinicie.", false);
        }
        if (provider == Provider.TAVILY) {
            try {
                return new Answer(Provider.TAVILY, tavily.search(query, tavilyCountry, searchId));
            } catch (WebSearchException e) {
                if (!e.isOutOfCredits() || !exaReady()) {
                    throw e;
                }
                log.info("Verificação na web: os créditos da Tavily acabaram; seguindo pela Exa");
            } catch (ApiException e) {
                // O limite local da Tavily chegou entre a escolha e a reserva.
                if (e.getStatus() != HttpStatus.CONFLICT || !exaReady()) {
                    throw e;
                }
            }
        }
        return new Answer(Provider.EXA, exa.search(query, countryCode, searchId));
    }

    private boolean exaReady() {
        return exa.isConfigured() && !quota.usage(Sku.WEB_SEARCH_EXA).blocked();
    }

    /** A última resposta da Tavily foi "créditos acabaram", há menos de {@link #TAVILY_REST}. */
    private boolean tavilyResting() {
        return quota.lastAnswered(Sku.WEB_SEARCH)
                .filter(a -> a.httpStatus() == 432 || a.httpStatus() == 433)
                .filter(a -> a.at().isAfter(clock.instant().minus(TAVILY_REST)))
                .isPresent();
    }

    // ── Apoio dos dois clientes ───────────────────────────────────────────────

    static RestClient restClient(String baseUrl, Duration connectTimeout, Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().requestFactory(factory).baseUrl(baseUrl).build();
    }

    static void pause(Duration delay) {
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WebSearchException("Verificação interrompida.", false);
        }
    }
}
