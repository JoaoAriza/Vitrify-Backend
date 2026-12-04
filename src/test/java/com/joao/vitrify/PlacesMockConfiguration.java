package com.joao.vitrify;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/**
 * Google Places de mentira (WireMock) para todos os testes de integração: o app aponta para
 * ele com uma chave falsa e retries de milissegundos. Os testes nunca chamam a API real
 * (HANDOFF §1, regra 4). Cada teste de busca registra as respostas que precisa.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PlacesMockConfiguration {

    public static final String TEST_API_KEY = "chave-de-teste-nao-e-real";
    public static final String TEST_WEB_KEY = "chave-da-web-tambem-de-teste";

    @Bean(destroyMethod = "stop")
    WireMockServer placesMock() {
        WireMockServer server = new WireMockServer(WireMockConfiguration.options()
                .bindAddress("127.0.0.1")
                .dynamicPort()
                .usingFilesUnderClasspath("wiremock"));
        server.start();
        return server;
    }

    @Bean
    DynamicPropertyRegistrar placesProperties(WireMockServer placesMock) {
        return registry -> {
            registry.add("app.places.base-url", placesMock::baseUrl);
            registry.add("app.geocoding.base-url", placesMock::baseUrl);
            registry.add("app.places.api-key", () -> TEST_API_KEY);
            registry.add("app.places.retry-base-delay", () -> "10ms");
            registry.add("app.places.page-token-retry-delay", () -> "10ms");
            // A busca na web (Tavily) é o mesmo servidor de mentira: POST /search.
            registry.add("app.web-search.base-url", placesMock::baseUrl);
            registry.add("app.web-search.api-key", () -> TEST_WEB_KEY);
            registry.add("app.web-search.retry-delay", () -> "10ms");
        };
    }
}
