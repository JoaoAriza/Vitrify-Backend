package com.joao.vitrify.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.shared.web.SiteDns.Answer;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** O DNS de verdade nunca é chamado: dois servidores de mentira, em 127.0.0.1, respondem o que cada teste diz. */
class SiteDnsTest {

    private static final int OK = 0;
    private static final int SERVFAIL = 2;
    private static final int NXDOMAIN = 3;
    /** Não responde. */
    private static final int SILENCE = -1;

    /** Um servidor de DNS mínimo: devolve a pergunta com o código escolhido, sem nenhum registro. */
    private static final class FakeServer implements AutoCloseable {

        final Map<String, Integer> codes = new ConcurrentHashMap<>();
        final List<String> asked = new CopyOnWriteArrayList<>();
        int others = OK;
        private final DatagramSocket socket;

        FakeServer() throws IOException {
            socket = new DatagramSocket(0, InetAddress.getLoopbackAddress());
            Thread thread = new Thread(this::serve, "dns-de-mentira");
            thread.setDaemon(true);
            thread.start();
        }

        String address() {
            return "127.0.0.1:" + socket.getLocalPort();
        }

        private void serve() {
            byte[] buffer = new byte[512];
            while (!socket.isClosed()) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);
                    byte[] message = Arrays.copyOf(packet.getData(), packet.getLength());
                    String name = nameIn(message);
                    asked.add(name);
                    int code = codes.getOrDefault(name, others);
                    if (code == SILENCE) {
                        continue;
                    }
                    message[2] = (byte) 0x81; // resposta, com recursão
                    message[3] = (byte) (0x80 | code);
                    socket.send(new DatagramPacket(message, message.length, packet.getSocketAddress()));
                } catch (IOException e) {
                    return;
                }
            }
        }

        private static String nameIn(byte[] message) {
            StringBuilder name = new StringBuilder();
            for (int at = 12; message[at] != 0; at += message[at] + 1) {
                name.append(name.isEmpty() ? "" : ".")
                        .append(new String(message, at + 1, message[at], StandardCharsets.US_ASCII));
            }
            return name.toString();
        }

        @Override
        public void close() {
            socket.close();
        }
    }

    private FakeServer first;
    private FakeServer second;

    @BeforeEach
    void start() throws IOException {
        first = new FakeServer();
        second = new FakeServer();
    }

    @AfterEach
    void stop() {
        first.close();
        second.close();
    }

    private SiteDns dns() {
        return new SiteDns(List.of(first.address(), second.address()), Clock.systemUTC());
    }

    private void gone(FakeServer server, String host) {
        server.codes.put(host, NXDOMAIN);
        server.codes.put("www." + host, NXDOMAIN);
    }

    @Test
    void soEstaForaDoArQuandoTodosDizemQueODominioNaoExisteComESemWww() {
        gone(first, "sartoria.it");
        gone(second, "sartoria.it");

        assertThat(dns().check("https://www.Sartoria.it/contatti?utm=a|b")).isEqualTo(Answer.GONE);
        assertThat(first.asked).containsExactly("sartoria.it", "www.sartoria.it");
        assertThat(second.asked).containsExactly("sartoria.it", "www.sartoria.it");
    }

    @Test
    void existeSeUmServidorOuOEnderecoComWwwResponde() {
        gone(first, "um-so.it");
        first.codes.put("com-www.it", NXDOMAIN);

        assertThat(dns().check("https://um-so.it")).isEqualTo(Answer.EXISTS);
        assertThat(dns().check("https://com-www.it")).isEqualTo(Answer.EXISTS);
        assertThat(dns().check("https://padaria.pt")).isEqualTo(Answer.EXISTS); // sem registro A, mas existe
    }

    @Test
    void falhaDoServidorNaoProvaNada() {
        first.codes.put("lento.it", SERVFAIL);
        gone(first, "metade.it");
        second.codes.put("metade.it", SERVFAIL);

        assertThat(dns().check("https://lento.it")).isEqualTo(Answer.UNKNOWN);
        assertThat(dns().check("https://metade.it")).isEqualTo(Answer.UNKNOWN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:8080", "http://192.168.0.1/admin", "https://", "não é um link", "http://[::1]/"})
    void oQueNaoEhDominioNemEhPerguntado(String url) {
        assertThat(dns().check(url)).isEqualTo(Answer.UNKNOWN);
        assertThat(first.asked).isEmpty();
    }

    @Test
    void semServidoresFicaDesligado() {
        SiteDns off = new SiteDns(List.of(""), Clock.systemUTC());

        assertThat(off.check("https://padaria.pt")).isEqualTo(Answer.UNKNOWN);
        assertThat(off.checkAll(List.of("https://padaria.pt"), Duration.ofSeconds(1))).isEmpty();
    }

    @Test
    void variosDeUmaVezPerguntaCadaEnderecoUmaVez() {
        gone(first, "morto.it");
        gone(second, "morto.it");

        Map<String, Answer> found = dns().checkAll(List.of("https://morto.it", "https://vivo.it", "https://morto.it"),
                Duration.ofSeconds(10));

        assertThat(found).containsExactlyInAnyOrderEntriesOf(
                Map.of("https://morto.it", Answer.GONE, "https://vivo.it", Answer.EXISTS));
        assertThat(first.asked).containsExactlyInAnyOrder("morto.it", "www.morto.it", "vivo.it");
    }

    /** Internet caída: 40 endereços não podem custar 40 esperas. */
    @Test
    void seNadaRespondeDesisteNasPrimeirasPerguntas() {
        first.others = SERVFAIL;

        Map<String, Answer> found = dns().checkAll(IntStream.range(0, 40).mapToObj(i -> "https://site" + i + ".it").toList(),
                Duration.ofSeconds(10));

        assertThat(found).hasSize(40);
        assertThat(found.values()).containsOnly(Answer.UNKNOWN);
        assertThat(first.asked).hasSizeLessThan(20);
    }

    @Test
    void recenteRepeteARespostaPorDezMinutosESemInternetEsperaUm() {
        gone(first, "morto.it");
        gone(second, "morto.it");
        first.codes.put("mudo.it", SILENCE);
        Instant[] now = {Instant.parse("2026-12-22T12:00:00Z")};
        Clock clock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now[0];
            }
        };
        SiteDns dns = new SiteDns(List.of(first.address(), second.address()), clock);

        assertThat(dns.recent("https://morto.it")).isEqualTo(Answer.GONE);
        first.codes.clear();
        first.codes.put("mudo.it", SILENCE);
        now[0] = now[0].plus(SiteDns.REUSE).minusSeconds(1);
        assertThat(dns.recent("https://morto.it")).isEqualTo(Answer.GONE);
        now[0] = now[0].plusSeconds(2);
        assertThat(dns.recent("https://morto.it")).isEqualTo(Answer.EXISTS); // voltou, e agora perguntou

        assertThat(dns.recent("https://mudo.it")).isEqualTo(Answer.UNKNOWN);
        int asked = first.asked.size();
        assertThat(dns.recent("https://outro.it")).isEqualTo(Answer.UNKNOWN);
        assertThat(first.asked).hasSize(asked);
        now[0] = now[0].plus(SiteDns.AFTER_FAILURE).plusSeconds(1);
        assertThat(dns.recent("https://outro.it")).isEqualTo(Answer.EXISTS);
    }
}
