package com.joao.vitrify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/** Fase 0: o app sobe, o Flyway aplica V1–V3 e o health responde UP. */
@IntegrationTest
class VitrifyApplicationTests {

    private static final List<String> SUPPORTED_LOCALES =
            List.of("pt-BR", "pt-PT", "es", "en", "fr", "de", "it", "pl");

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ServletWebServerApplicationContext app;

    /** JDK-8335362: no Windows, retomar uma thread virtual de pilha funda derruba a JVM (foi o 502 na Fila do dia). */
    @Test
    void requisicoesEAsyncNaoRodamEmThreadVirtual() throws Exception {
        Executor tomcat = ((TomcatWebServer) app.getWebServer()).getTomcat().getConnector()
                .getProtocolHandler().getExecutor();
        Executor async = app.getBean("applicationTaskExecutor", Executor.class);

        assertThat(runsOnVirtualThread(tomcat)).as("Tomcat").isFalse();
        assertThat(runsOnVirtualThread(async)).as("@Async").isFalse();
    }

    private static boolean runsOnVirtualThread(Executor executor) throws Exception {
        return CompletableFuture.supplyAsync(() -> Thread.currentThread().isVirtual(), executor)
                .get(10, TimeUnit.SECONDS);
    }

    @Test
    void healthRespondeUpSemLogin() {
        HttpResponse<String> response = new ApiClient(port).get("/actuator/health");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.status")).isEqualTo("UP");
    }

    @Test
    void configuracaoUnicaNasceComOsPadroesDoHandoff() {
        var settings = jdbc.queryForMap(
                "select daily_send_cap, hourly_send_cap, min_send_interval_s, no_response_days, diversity_max_pct "
                        + "from app_settings");
        assertThat(settings)
                .containsEntry("daily_send_cap", 20)
                .containsEntry("hourly_send_cap", 5)
                .containsEntry("min_send_interval_s", 180)
                .containsEntry("no_response_days", 7)
                .containsEntry("diversity_max_pct", 50);
    }

    @Test
    void bancoRecusaLimiteDiarioAcimaDe50() {
        assertThatThrownBy(() -> jdbc.update("update app_settings set daily_send_cap = 51"))
                .hasMessageContaining("app_settings_daily_send_cap_check");
    }

    @Test
    void todoIdiomaPadraoDePaisTemTemplateDeCadaFinalidade() {
        List<String> localesDosPaises = jdbc.queryForList(
                "select distinct default_locale from country_locale", String.class);
        assertThat(SUPPORTED_LOCALES).containsAll(localesDosPaises);

        for (String purpose : List.of("AMOSTRA", "CONVITE", "VIDEO", "BENEFICIOS_AMOSTRA", "BENEFICIOS_VIDEO",
                "PROPOSTA")) {
            List<String> comTemplate = jdbc.queryForList(
                    "select locale from message_template where is_default and purpose = ?", String.class, purpose);
            assertThat(comTemplate).as("templates padrão de %s", purpose)
                    .containsExactlyInAnyOrderElementsOf(SUPPORTED_LOCALES);
        }
    }

    @Test
    void bancoRecusaFinalidadeDeTemplateDesconhecida() {
        assertThatThrownBy(() -> jdbc.update("insert into message_template (locale, purpose, name, body) "
                + "values ('pt-BR', 'OUTRA', 'x', 'y')"))
                .hasMessageContaining("message_template_purpose_check");
    }

    @Test
    void primeiroContatoAvisaQueEhAmostraEmParagrafosEOAntigoFicaComoOpcao() {
        Map<String, String> soUmaAmostra = Map.of("pt-BR", "É só uma amostra", "pt-PT", "É apenas uma amostra",
                "es", "Es solo una muestra", "en", "It's just a sample", "fr", "Ce n'est qu'un exemple",
                "de", "Es ist nur ein Beispiel", "it", "È solo un esempio", "pl", "To tylko przykład");
        for (String purpose : List.of("AMOSTRA", "CONVITE")) {
            for (String locale : SUPPORTED_LOCALES) {
                String body = jdbc.queryForObject("select body from message_template "
                        + "where is_default and purpose = ? and locale = ?", String.class, purpose, locale);
                assertThat(body).as("%s %s", purpose, locale)
                        .contains(soUmaAmostra.get(locale), "{{meuNome}}", "{{estabelecimento}}", "\n\n")
                        .doesNotContain("\r");
                assertThat(jdbc.queryForObject("select count(*) from message_template where not is_default "
                        + "and purpose = ? and locale = ? and name like '% (anterior)'", Integer.class, purpose, locale))
                        .as("antigo de %s %s", purpose, locale).isEqualTo(1);
            }
        }
    }

    @Test
    void templatesSoUsamVariaveisConhecidas() {
        List<String> bodies = jdbc.queryForList("select body from message_template", String.class);
        var variavel = Pattern.compile("\\{\\{(\\w+)}}");
        var conhecidas = List.of("estabelecimento", "cidade", "meuNome", "minhaEmpresa", "link",
                "pacote", "itens", "valores", "siteAntigo");
        for (String body : bodies) {
            variavel.matcher(body).results()
                    .map(m -> m.group(1))
                    .forEach(nome -> assertThat(conhecidas).as("variável em: %s", body).contains(nome));
        }
    }
}
