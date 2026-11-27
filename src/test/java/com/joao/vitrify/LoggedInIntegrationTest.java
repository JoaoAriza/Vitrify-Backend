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

    protected ApiClient api;

    @BeforeEach
    void loginAsAdmin() {
        // O contexto é compartilhado com os testes de auth, que trocam a senha e gastam o rate limit.
        jdbc.update("update app_user set password_hash = ?, password_changed_at = null",
                passwordEncoder.encode(IntegrationTest.ADMIN_SEED_PASSWORD));
        rateLimiter.reset();
        api = new ApiClient(port);
        assertThat(api.login(IntegrationTest.ADMIN_EMAIL, IntegrationTest.ADMIN_SEED_PASSWORD).statusCode())
                .isEqualTo(200);
    }
}
