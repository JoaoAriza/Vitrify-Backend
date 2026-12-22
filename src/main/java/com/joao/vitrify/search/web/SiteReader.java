package com.joao.vitrify.search.web;

import com.joao.vitrify.search.web.WebPresence.Page;
import java.io.ByteArrayOutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Abre a página inicial de um candidato a site do negócio. O resumo da busca quase nunca tem o
 * telefone, e é ele que prova que o site é deste negócio e não de um xará.
 *
 * <p>O endereço vem da internet, então só abre site público ({@link #isPublic}): sem isso, um
 * resultado que apontasse (ou redirecionasse) para 127.0.0.1 ou para o roteador faria o backend
 * bater lá dentro. Só GET, sem cookie, sem executar nada, com limite de tempo e de tamanho.
 */
@Component
public class SiteReader {

    static final Duration TIMEOUT = Duration.ofSeconds(10);
    /**
     * Para os endereços que eu só imaginei: domínio morto que não responde é comum, e quem existe abriu em
     * menos de 2 s nos testes com sites de verdade.
     */
    static final Duration GUESS_TIMEOUT = Duration.ofSeconds(5);
    static final int MAX_BYTES = 2 * 1024 * 1024;
    static final int MAX_REDIRECTS = 4;

    private static final Logger log = LoggerFactory.getLogger(SiteReader.class);
    private static final Pattern CHARSET = Pattern.compile("charset\\s*=\\s*[\"']?([A-Za-z0-9._:-]+)",
            Pattern.CASE_INSENSITIVE);
    /** Onde o meta charset tem de estar, pela regra do HTML. */
    private static final int CHARSET_WITHIN = 1024;

    private final boolean enabled;
    private final Predicate<URI> allowed;
    private final Duration timeout;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER) // cada salto passa pela mesma checagem
            .build();

    /** @param enabled false nos testes: lá, nenhum endereço de exemplo pode ser aberto de verdade */
    @Autowired
    public SiteReader(@Value("${app.web-search.open-sites:true}") boolean enabled) {
        this(enabled, SiteReader::isPublic, TIMEOUT);
    }

    SiteReader(boolean enabled, Predicate<URI> allowed, Duration timeout) {
        this.enabled = enabled;
        this.allowed = allowed;
        this.timeout = timeout;
    }

    /** @return a página, com o endereço pedido; null se não abriu (fora do ar, bloqueado, não é HTML) */
    public Page open(String url) {
        Page page = enabled ? read(url, System.nanoTime() + timeout.toNanos()) : null;
        return page == null ? null : new Page(url, page.title(), page.text());
    }

    /**
     * As páginas iniciais de domínios que podem nem existir, todas ao mesmo tempo (cada um é um servidor
     * diferente); quem não respondeu no prazo fica de fora. Vêm com o endereço aonde o domínio leva: se
     * redireciona para o Facebook, é um Facebook.
     *
     * @param hosts sem "https://" nem "www."
     */
    public List<Page> openHomes(List<String> hosts) {
        if (!enabled || hosts.isEmpty()) {
            return List.of();
        }
        ExecutorService threads = Executors.newFixedThreadPool(hosts.size(), task -> {
            Thread thread = new Thread(task, "palpite");
            thread.setDaemon(true);
            return thread;
        });
        try {
            // O prazo é aqui também: a consulta de DNS de um domínio quebrado demora e não dá para interromper.
            return threads.invokeAll(hosts.stream().map(host -> (Callable<Page>) () -> home(host)).toList(),
                            guessTimeout().toMillis(), TimeUnit.MILLISECONDS).stream()
                    .filter(page -> page.state() == Future.State.SUCCESS).map(Future::resultNow)
                    .filter(Objects::nonNull).toList();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        } finally {
            threads.shutdownNow();
        }
    }

    /** Há quem só responda com "www." ou sem https. O prazo é um só para as quatro tentativas. */
    private Page home(String host) {
        long deadline = System.nanoTime() + guessTimeout().toNanos();
        return Stream.of("https://", "https://www.", "http://", "http://www.")
                .map(start -> read(start + host, deadline)).filter(Objects::nonNull).findFirst().orElse(null);
    }

    private Duration guessTimeout() {
        return timeout.compareTo(GUESS_TIMEOUT) < 0 ? timeout : GUESS_TIMEOUT;
    }

    /** @return a página, com o endereço em que ela estava depois dos redirecionamentos */
    private Page read(String url, long deadline) {
        try {
            URI uri = URI.create(url);
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (!allowed.test(uri)) {
                    return null;
                }
                HttpResponse<byte[]> response = get(uri, deadline);
                Optional<String> location = response.headers().firstValue("location");
                if (response.statusCode() / 100 == 3 && location.isPresent()) {
                    uri = uri.resolve(location.get().trim());
                    continue;
                }
                return response.statusCode() == 200 && isHtml(response.headers())
                        ? HtmlPage.parse(uri.toString(), decode(response)) : null;
            }
        } catch (IllegalArgumentException | ExecutionException | TimeoutException e) {
            log.debug("Não abri {} ({})", url, e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return null;
    }

    private HttpResponse<byte[]> get(URI uri, long deadline)
            throws InterruptedException, ExecutionException, TimeoutException {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .header("User-Agent", "Mozilla/5.0 (compatible; SiteCheck/1.0)")
                .header("Accept", "text/html,application/xhtml+xml")
                .GET().build();
        CompletableFuture<HttpResponse<byte[]>> exchange = http.sendAsync(request, info -> new FirstBytes());
        try {
            // O prazo é do pedido inteiro: um site que pinga um byte por vez não segura a verificação.
            return exchange.get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } finally {
            exchange.cancel(true);
        }
    }

    private static boolean isHtml(HttpHeaders headers) {
        return headers.firstValue("content-type").map(t -> t.toLowerCase().contains("html")).orElse(true)
                && headers.firstValue("content-encoding").map("identity"::equalsIgnoreCase).orElse(true);
    }

    private static String decode(HttpResponse<byte[]> response) {
        byte[] body = response.body();
        String start = new String(body, 0, Math.min(body.length, CHARSET_WITHIN), StandardCharsets.ISO_8859_1);
        return new String(body, charset(response.headers().firstValue("content-type").orElse(""))
                .or(() -> charset(start)).orElse(StandardCharsets.UTF_8));
    }

    private static Optional<Charset> charset(String declaration) {
        Matcher m = CHARSET.matcher(declaration);
        try {
            return m.find() ? Optional.of(Charset.forName(m.group(1))) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    // ── Só a internet ─────────────────────────────────────────────────────────

    /**
     * Um site comum: http(s) na porta de sempre, com domínio, e todos os endereços dele públicos. O Java
     * guarda a resposta do DNS por 30 s, então a conexão logo em seguida usa os endereços conferidos aqui.
     */
    static boolean isPublic(URI uri) {
        String host = uri.getHost();
        if (host == null || uri.getUserInfo() != null || uri.getPort() != -1
                || !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || !host.matches("(?i)([a-z0-9_-]+\\.)+[a-z][a-z0-9-]*")) { // sem IP, sem "localhost"
            return false;
        }
        try {
            return List.of(InetAddress.getAllByName(host)).stream().allMatch(SiteReader::isPublic);
        } catch (UnknownHostException e) {
            return false;
        }
    }

    static boolean isPublic(InetAddress address) {
        if (address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] b = address.getAddress();
        int first = b[0] & 0xff;
        int second = b[1] & 0xff;
        if (address instanceof Inet4Address) {
            return first != 0 && first < 240                                  // "esta rede", reservados
                    && !(first == 100 && second >= 64 && second < 128)         // rede da operadora (CGNAT)
                    && !(first == 192 && second == 0 && b[2] == 0)             // uso da IETF
                    && !(first == 198 && (second == 18 || second == 19));      // testes de desempenho
        }
        // IPv6: só o espaço público de hoje (2000::/3), sem os que embrulham um IPv4 (6to4 e Teredo).
        boolean teredo = first == 0x20 && second == 0x01 && b[2] == 0 && b[3] == 0;
        return (first & 0xe0) == 0x20 && !(first == 0x20 && second == 0x02) && !teredo;
    }

    /** Guarda até {@link #MAX_BYTES} e desliga: o telefone do rodapé está bem antes disso. */
    private static final class FirstBytes implements HttpResponse.BodySubscriber<byte[]> {

        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;

        @Override
        public CompletionStage<byte[]> getBody() {
            return body;
        }

        @Override
        public void onSubscribe(Flow.Subscription s) {
            subscription = s;
            s.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                byte[] chunk = new byte[Math.min(buffer.remaining(), MAX_BYTES - bytes.size())];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            if (bytes.size() >= MAX_BYTES) {
                subscription.cancel();
                onComplete();
            }
        }

        @Override
        public void onError(Throwable error) {
            body.completeExceptionally(error);
        }

        @Override
        public void onComplete() {
            body.complete(bytes.toByteArray());
        }
    }
}
