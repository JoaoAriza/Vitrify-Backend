package com.joao.vitrify.search.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.search.web.WebPresence.Page;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Abrir a página inicial de um site desconhecido, e só da internet. */
class SiteReaderTest {

    /** O endereço vem de um resultado de busca: não pode levar o backend para dentro da minha rede. */
    @Nested
    class SoAInternet {

        @ParameterizedTest
        @ValueSource(strings = {"127.0.0.1", "0.0.0.0", "10.1.2.3", "172.16.0.1", "192.168.0.1", "169.254.169.254", "100.64.0.1",
                "192.0.0.8", "198.18.0.1", "224.0.0.1", "240.0.0.1", "255.255.255.255", "::1", "::", "fe80::1", "fc00::1",
                "fd12:3456::1", "ff02::1", "::ffff:127.0.0.1", "2002:7f00:1::", "2001:0:1::1", "64:ff9b::7f00:1"})
        void enderecoDeDentroOuReservadoNao(String ip) throws Exception {
            assertThat(SiteReader.isPublic(InetAddress.getByName(ip))).isFalse();
        }

        @ParameterizedTest
        @ValueSource(strings = {"8.8.8.8", "172.32.0.1", "100.128.0.1", "198.20.0.1", "2606:4700::1", "2a00:1450::1"})
        void enderecoPublicoSim(String ip) throws Exception {
            assertThat(SiteReader.isPublic(InetAddress.getByName(ip))).isTrue();
        }

        /** Nenhum destes chega a consultar o DNS, fora o localhost. */
        @ParameterizedTest
        @ValueSource(strings = {"http://localhost/", "http://127.0.0.1/", "http://2130706433/", "http://0x7f.1/", "http://[::1]/",
                "http://8.8.8.8/", "https://exemplo.com:8081/", "https://u:s@exemplo.com/", "file:///c:/x", "ftp://exemplo.com/",
                "http://intranet/", "mailto:a@exemplo.com"})
        void soHttpNaPortaDeSempreComDominio(String url) {
            assertThat(SiteReader.isPublic(URI.create(url))).isFalse();
        }
    }

    @Nested
    class Abrir {

        private final ExecutorService threads = Executors.newCachedThreadPool();
        private final AtomicInteger requests = new AtomicInteger();
        private HttpServer server;
        private String base;

        @BeforeEach
        void start() throws IOException {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(threads);
            server.start();
            base = "http://127.0.0.1:" + server.getAddress().getPort();
        }

        @AfterEach
        void stop() {
            server.stop(0);
            threads.shutdownNow();
        }

        private void serve(String path, int status, String header, String value, byte[] body) {
            server.createContext(path, exchange -> {
                requests.incrementAndGet();
                exchange.getResponseHeaders().add(header, value);
                exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
        }

        private void html(String path, String body) {
            serve(path, 200, "Content-Type", "text/html; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
        }

        private Page open(String path) {
            return new SiteReader(true, uri -> !uri.getPath().startsWith("/proibido"), Duration.ofSeconds(2))
                    .open(base + path);
        }

        @Test
        void segueORedirecionamentoEGuardaOEnderecoPedido() {
            serve("/velho", 301, "Location", "/novo", new byte[0]);
            html("/novo", "<title>Açaí</title><p>Dublin");

            assertThat(open("/velho")).isEqualTo(new Page(base + "/velho", "Açaí", "Dublin"));
        }

        /** O primeiro endereço é público, o segundo não: a checagem vale para cada salto. */
        @Test
        void naoSegueParaUmEnderecoProibido() {
            serve("/x", 302, "Location", "/proibido", new byte[0]);
            html("/proibido", "segredo");

            assertThat(open("/x")).isNull();
            assertThat(requests).hasValue(1);
        }

        @Test
        void redirecionamentoSemFimParaNoLimite() {
            serve("/roda", 302, "Location", "/roda", new byte[0]);

            assertThat(open("/roda")).isNull();
            assertThat(requests).hasValue(SiteReader.MAX_REDIRECTS + 1);
        }

        @Test
        void respeitaOCharsetDaPagina() {
            serve("/latin", 200, "Content-Type", "text/html",
                    "<meta charset=\"iso-8859-1\"><p>São João".getBytes(StandardCharsets.ISO_8859_1));
            serve("/estranho", 200, "Content-Type", "text/html; charset=nao-existe", "<p>São".getBytes(StandardCharsets.UTF_8));

            assertThat(open("/latin").text()).isEqualTo("São João");
            assertThat(open("/estranho").text()).isEqualTo("São");
        }

        @Test
        void erroOuOutroTipoDeArquivoNaoEPagina() {
            serve("/404", 404, "Content-Type", "text/html", "x".getBytes());
            serve("/pdf", 200, "Content-Type", "application/pdf", "x".getBytes());

            assertThat(open("/404")).isNull();
            assertThat(open("/pdf")).isNull();
            assertThat(open("/ um espaço")).isNull();
            assertThat(new SiteReader(true, uri -> true, Duration.ofSeconds(2)).open("http://127.0.0.1:1/")).isNull();
            assertThat(new SiteReader(false, uri -> true, Duration.ofSeconds(2)).open(base + "/404")).isNull();
        }

        @Test
        void paginaEnormeLeSoOComeco() {
            html("/grande", "<title>Grande</title>" + "a".repeat(3 * SiteReader.MAX_BYTES));

            Page page = open("/grande");

            assertThat(page.title()).isEqualTo("Grande");
            assertThat(page.text().length()).isLessThanOrEqualTo(HtmlPage.MAX_CHARS);
        }

        /** Pinga um byte por vez: o prazo é do pedido inteiro, não só do começo. */
        @Test
        void siteLentoNaoSeguraAVerificacao() {
            server.createContext("/lento", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "text/html");
                exchange.sendResponseHeaders(200, 0);
                try (OutputStream out = exchange.getResponseBody()) {
                    for (int i = 0; i < 100; i++) {
                        out.write('a');
                        out.flush();
                        Thread.sleep(200);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            long start = System.nanoTime();

            assertThat(open("/lento")).isNull();
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
        }

        /** Só "http://" e sem "www.": aqui não há certificado, e "www.127.0.0.1" iria para o DNS de verdade. */
        private List<Page> openHomes(String... hosts) {
            return new SiteReader(true, uri -> uri.getScheme().equals("http") && !uri.getHost().startsWith("www.")
                    && !uri.getPath().startsWith("/proibido"), Duration.ofSeconds(2)).openHomes(List.of(hosts));
        }

        /** Palpite de domínio: quem não responde não segura os outros, e vale o endereço aonde ele leva. */
        @Test
        void palpitesAoMesmoTempoComOEnderecoFinal() throws IOException {
            serve("/", 301, "Location", "/inicio", new byte[0]);
            html("/inicio", "<title>Azlan</title><p>Sheffield");
            String host = base.substring("http://".length());

            try (ServerSocket silent = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
                long start = System.nanoTime();

                assertThat(openHomes("127.0.0.1:" + silent.getLocalPort(), host, "127.0.0.1:1"))
                        .containsExactly(new Page(base + "/inicio", "Azlan", "Sheffield"));
                assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
            }
        }

        @Test
        void palpiteTambemNaoEntraEmEnderecoProibido() {
            serve("/", 302, "Location", "/proibido", new byte[0]);
            html("/proibido", "segredo");

            assertThat(openHomes(base.substring("http://".length()))).isEmpty();
            assertThat(requests).hasValue(1);
            assertThat(openHomes()).isEmpty();
            assertThat(new SiteReader(false, uri -> true, Duration.ofSeconds(2)).openHomes(List.of("x.pt"))).isEmpty();
        }
    }
}
