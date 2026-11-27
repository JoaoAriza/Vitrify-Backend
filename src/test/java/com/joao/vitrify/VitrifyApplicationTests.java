package com.joao.vitrify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/** Fase 0: o app sobe, o Flyway aplica V1–V3 e o health responde UP. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class VitrifyApplicationTests {

    private static final List<String> SUPPORTED_LOCALES =
            List.of("pt-BR", "pt-PT", "es", "en", "fr", "de", "it");

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void healthResponde200ComStatusUp() {
        assertThat(mvc.get().uri("/actuator/health"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.status")
                .isEqualTo("UP");
    }

    @Test
    void configuracaoUnicaNasceComOsPadroesDoHandoff() {
        var settings = jdbc.queryForMap(
                "select daily_send_cap, min_send_interval_s, no_response_days, diversity_max_pct from app_settings");
        assertThat(settings)
                .containsEntry("daily_send_cap", 20)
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
    void todoIdiomaPadraoDePaisTemTemplateDePrimeiroContatoEDeVideo() {
        List<String> localesDosPaises = jdbc.queryForList(
                "select distinct default_locale from country_locale", String.class);
        assertThat(SUPPORTED_LOCALES).containsAll(localesDosPaises);

        for (String purpose : List.of("AMOSTRA", "VIDEO")) {
            List<String> comTemplate = jdbc.queryForList(
                    "select locale from message_template where is_default and purpose = ?", String.class, purpose);
            assertThat(comTemplate).as("templates padrão de %s", purpose)
                    .containsExactlyInAnyOrderElementsOf(SUPPORTED_LOCALES);
        }
    }

    @Test
    void templatesSoUsamVariaveisConhecidas() {
        List<String> bodies = jdbc.queryForList("select body from message_template", String.class);
        var variavel = Pattern.compile("\\{\\{(\\w+)}}");
        var conhecidas = List.of("estabelecimento", "cidade", "meuNome", "minhaEmpresa", "link");
        for (String body : bodies) {
            variavel.matcher(body).results()
                    .map(m -> m.group(1))
                    .forEach(nome -> assertThat(conhecidas).as("variável em: %s", body).contains(nome));
        }
    }
}
