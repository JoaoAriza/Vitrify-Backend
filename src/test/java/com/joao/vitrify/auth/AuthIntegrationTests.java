package com.joao.vitrify.auth;

import static com.joao.vitrify.IntegrationTest.ADMIN_EMAIL;
import static com.joao.vitrify.IntegrationTest.ADMIN_EMAIL_AS_TYPED;
import static com.joao.vitrify.IntegrationTest.ADMIN_SEED_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.ApiClient;
import com.joao.vitrify.IntegrationTest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Fase 1 (HANDOFF §4.1 e §10): seed, login, rate limit, CSRF, rotas protegidas, troca de senha. */
@IntegrationTest
class AuthIntegrationTests {

    private static final String NEW_PASSWORD = "uma-senha-nova-e-longa";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private LoginRateLimiter rateLimiter;

    @Autowired
    private AdminSeeder seeder;

    private ApiClient client;

    @BeforeEach
    void setUp() {
        // Contexto compartilhado entre os testes: volta o admin para a senha do seed
        // e zera o contador do rate limit (todos os testes saem de 127.0.0.1).
        jdbc.update("update app_user set password_hash = ?, password_changed_at = null",
                passwordEncoder.encode(ADMIN_SEED_PASSWORD));
        rateLimiter.reset();
        client = new ApiClient(port);
    }

    @Nested
    class Seed {

        @Test
        void criaUmAdminComEmailNormalizadoESenhaEmBcrypt() {
            var admin = jdbc.queryForMap("select email, password_hash, role, password_changed_at from app_user");

            assertThat(admin.get("email")).isEqualTo(ADMIN_EMAIL);
            assertThat(admin.get("role")).isEqualTo("ADMIN");
            assertThat((String) admin.get("password_hash")).startsWith("$2").doesNotContain(ADMIN_SEED_PASSWORD);
            assertThat(admin.get("password_changed_at")).isNull();
        }

        @Test
        void naoCriaOutroUsuarioQuandoATabelaJaTemAlguem() {
            ApplicationArguments noArgs = new DefaultApplicationArguments();
            seeder.run(noArgs);
            seeder.run(noArgs);

            assertThat(jdbc.queryForObject("select count(*) from app_user", Integer.class)).isEqualTo(1);
        }
    }

    @Nested
    class RotasProtegidas {

        @Test
        void apiEPreviewExigemLogin() {
            for (String path : List.of("/api/auth/me", "/api/clients", "/preview/qualquer-slug")) {
                HttpResponse<String> response = client.get(path);
                assertThat(response.statusCode()).as(path).isEqualTo(401);
                assertThat(response.headers().firstValue("Content-Type")).as(path)
                        .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
            }
        }

        @Test
        void healthContinuaPublico() {
            assertThat(client.get("/actuator/health").statusCode()).isEqualTo(200);
        }

        @Test
        void loginSemTokenCsrfEhRecusado() {
            client.primeCsrf();
            HttpResponse<String> response = client.postWithoutCsrf("/api/auth/login",
                    "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(ADMIN_EMAIL, ADMIN_SEED_PASSWORD));

            assertThat(response.statusCode()).isEqualTo(403);
            assertThat((String) JsonPath.read(response.body(), "$.detail")).contains("CSRF");
        }

        @Test
        void primeiroGetJaEntregaOCookieCsrfComSameSiteStrict() {
            HttpResponse<String> response = client.get("/api/auth/me");

            assertThat(client.cookie("XSRF-TOKEN")).isPresent();
            assertThat(response.headers().allValues("Set-Cookie"))
                    .anySatisfy(cookie -> assertThat(cookie).startsWith("XSRF-TOKEN=").contains("SameSite=Strict"));
        }
    }

    @Nested
    class Login {

        @Test
        void comAsCredenciaisDoSeedAbreSessaoHttpOnlyESameSiteStrict() {
            HttpResponse<String> response = client.login(ADMIN_EMAIL_AS_TYPED, ADMIN_SEED_PASSWORD);

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat((String) JsonPath.read(response.body(), "$.email")).isEqualTo(ADMIN_EMAIL);
            assertThat((Boolean) JsonPath.read(response.body(), "$.passwordChanged")).isFalse();
            assertThat(response.headers().allValues("Set-Cookie"))
                    .anySatisfy(cookie -> assertThat(cookie)
                            .startsWith("VITRIFY_SESSION=")
                            .contains("HttpOnly")
                            .containsIgnoringCase("SameSite=Strict"));
            // O login troca o token CSRF e já entrega o novo — o próximo POST não pode tomar 403.
            assertThat(client.cookie("XSRF-TOKEN")).isPresent();

            HttpResponse<String> me = client.get("/api/auth/me");
            assertThat(me.statusCode()).isEqualTo(200);
            assertThat((String) JsonPath.read(me.body(), "$.email")).isEqualTo(ADMIN_EMAIL);
            assertThat(jdbc.queryForObject("select last_login_at is not null from app_user", Boolean.class)).isTrue();
        }

        @Test
        void senhaErradaEEmailInexistenteDevolvemAMesmaMensagem() {
            HttpResponse<String> senhaErrada = client.login(ADMIN_EMAIL, "senha-errada");
            HttpResponse<String> emailInexistente = client.login("ninguem@vitrify.test", ADMIN_SEED_PASSWORD);

            for (HttpResponse<String> response : List.of(senhaErrada, emailInexistente)) {
                assertThat(response.statusCode()).isEqualTo(401);
                assertThat((String) JsonPath.read(response.body(), "$.detail")).isEqualTo("Credenciais inválidas.");
            }
        }

        @Test
        void camposVaziosDevolvem400ComErroPorCampo() {
            client.primeCsrf();
            HttpResponse<String> response = client.post("/api/auth/login", "{\"email\":\"\",\"password\":\"\"}");

            assertThat(response.statusCode()).isEqualTo(400);
            assertThat((String) JsonPath.read(response.body(), "$.errors.email")).isEqualTo("Informe o e-mail.");
            assertThat((String) JsonPath.read(response.body(), "$.errors.password")).isEqualTo("Informe a senha.");
        }

        @Test
        void sextaTentativaNoMesmoMinutoEhBloqueadaMesmoComASenhaCerta() {
            for (int i = 1; i <= LoginRateLimiter.MAX_ATTEMPTS; i++) {
                assertThat(client.login(ADMIN_EMAIL, "senha-errada-" + i).statusCode()).as("tentativa %d", i)
                        .isEqualTo(401);
            }

            HttpResponse<String> sexta = client.login(ADMIN_EMAIL, ADMIN_SEED_PASSWORD);

            assertThat(sexta.statusCode()).isEqualTo(429);
            assertThat(sexta.headers().firstValue("Retry-After")).hasValueSatisfying(
                    seconds -> assertThat(Integer.parseInt(seconds)).isBetween(1, 60));
            assertThat((String) JsonPath.read(sexta.body(), "$.detail")).startsWith("Muitas tentativas de login");
            assertThat(client.cookie("VITRIFY_SESSION")).isEmpty();
        }

        @Test
        void logoutEncerraASessao() {
            client.login(ADMIN_EMAIL, ADMIN_SEED_PASSWORD);
            assertThat(client.get("/api/auth/me").statusCode()).isEqualTo(200);

            assertThat(client.post("/api/auth/logout", "").statusCode()).isEqualTo(204);

            assertThat(client.get("/api/auth/me").statusCode()).isEqualTo(401);
        }
    }

    @Nested
    class TrocaDeSenha {

        @Test
        void trocaMarcaASenhaComoAlteradaEOLoginPassaAUsarANova() {
            client.login(ADMIN_EMAIL, ADMIN_SEED_PASSWORD);

            HttpResponse<String> response = client.put("/api/auth/password",
                    passwordBody(ADMIN_SEED_PASSWORD, NEW_PASSWORD));

            assertThat(response.statusCode()).isEqualTo(204);
            assertThat((Boolean) JsonPath.read(client.get("/api/auth/me").body(), "$.passwordChanged")).isTrue();

            ApiClient outroNavegador = new ApiClient(port);
            assertThat(outroNavegador.login(ADMIN_EMAIL, ADMIN_SEED_PASSWORD).statusCode()).isEqualTo(401);
            assertThat(outroNavegador.login(ADMIN_EMAIL, NEW_PASSWORD).statusCode()).isEqualTo(200);
        }

        @Test
        void senhaAtualErradaEhRecusada() {
            client.login(ADMIN_EMAIL, ADMIN_SEED_PASSWORD);

            HttpResponse<String> response = client.put("/api/auth/password", passwordBody("nao-eh-a-atual", NEW_PASSWORD));

            assertThat(response.statusCode()).isEqualTo(400);
            assertThat((String) JsonPath.read(response.body(), "$.errors.currentPassword"))
                    .isEqualTo("Senha atual incorreta.");
        }

        @Test
        void novaSenhaComMenosDe12CaracteresEhRecusada() {
            client.login(ADMIN_EMAIL, ADMIN_SEED_PASSWORD);

            HttpResponse<String> response = client.put("/api/auth/password",
                    passwordBody(ADMIN_SEED_PASSWORD, "curta-11chr"));

            assertThat(response.statusCode()).isEqualTo(400);
            assertThat((String) JsonPath.read(response.body(), "$.errors.newPassword")).contains("12 caracteres");
            assertThat(jdbc.queryForObject("select password_changed_at is null from app_user", Boolean.class))
                    .isTrue();
        }

        @Test
        void exigeLogin() {
            client.primeCsrf();
            assertThat(client.put("/api/auth/password", passwordBody(ADMIN_SEED_PASSWORD, NEW_PASSWORD)).statusCode())
                    .isEqualTo(401);
        }

        private static String passwordBody(String current, String next) {
            return "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next);
        }
    }
}
