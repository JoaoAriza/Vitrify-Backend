package com.joao.vitrify;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.auth.LoginRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Base para testes de API que precisam de sessão: cada teste começa logado como admin. */
@IntegrationTest
public abstract class LoggedInIntegrationTest {

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private LoginRateLimiter rateLimiter;

    @Autowired
    protected TestClock clock;

    @Autowired
    protected PlacesMockConfiguration.FakeDns dns;

    protected ApiClient api;

    @BeforeEach
    void loginAsAdmin() {
        // Relógio real e Fila do dia zerada com as configurações padrão da V1: um teste que
        // parou o tempo ou mexeu nas janelas não vaza para o próximo.
        clock.reset();
        dns.answers.clear();
        jdbc.update("delete from daily_queue");
        jdbc.update("delete from outcome");
        jdbc.update("delete from search");
        jdbc.update("delete from api_usage_log");
        jdbc.update("delete from known_place");
        jdbc.update("""
                update app_settings set daily_send_cap = default, min_send_interval_s = default,
                       hourly_send_cap = default,
                       client_window = default, owner_availability = default, queue_generation_time = default,
                       diversity_max_pct = default, brake_refusal_pct = default, brake_block_count = default,
                       maps_monthly_limit_enterprise = default, maps_monthly_limit_essentials = default,
                       maps_monthly_limit_details = default, no_response_days = default,
                       first_contact_mode = default,
                       web_search_monthly_limit = 0, exa_monthly_limit = 0""");
        // Verificação na web desligada (limite 0 na Tavily e na Exa): só os testes dela ligam, para os de busca
        // não dispararem outra.
        jdbc.update("delete from web_check");
        // O contexto é compartilhado com os testes de auth, que trocam a senha e gastam o rate limit.
        jdbc.update("update app_user set password_hash = ?, password_changed_at = null",
                passwordEncoder.encode(IntegrationTest.ADMIN_SEED_PASSWORD));
        rateLimiter.reset();
        api = new ApiClient(port);
        assertThat(api.login(IntegrationTest.ADMIN_EMAIL, IntegrationTest.ADMIN_SEED_PASSWORD).statusCode())
                .isEqualTo(200);
    }

    /** Pasta do cliente no storage ("barbearia-navalha-3f9a1c"). */
    protected String folder(String clientId) {
        return jdbc.queryForObject("select folder from client where id = ?::uuid", String.class, clientId);
    }
}
