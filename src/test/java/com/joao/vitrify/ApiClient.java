package com.joao.vitrify;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;

/**
 * Cliente HTTP de teste que se comporta como o navegador + axios: guarda cookies e, em
 * POST/PUT, copia o cookie XSRF-TOKEN para o header X-XSRF-TOKEN.
 */
public final class ApiClient {

    private final String baseUrl;
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
    private final HttpClient http;

    public ApiClient(int port) {
        this.baseUrl = "http://127.0.0.1:" + port;
        this.http = HttpClient.newBuilder().cookieHandler(cookies).build();
    }

    public HttpResponse<String> get(String path) {
        return send(HttpRequest.newBuilder(uri(path)).GET());
    }

    public HttpResponse<String> post(String path, String json) {
        return send(withCsrf(jsonRequest(path).POST(body(json))));
    }

    public HttpResponse<String> put(String path, String json) {
        return send(withCsrf(jsonRequest(path).PUT(body(json))));
    }

    public HttpResponse<String> delete(String path) {
        return send(withCsrf(HttpRequest.newBuilder(uri(path)).DELETE()));
    }

    public HttpResponse<byte[]> getBytes(String path) {
        return getBytes(path, null);
    }

    /** @param range header Range ("bytes=0-99"), como o &lt;video&gt; pede; nulo = arquivo inteiro */
    public HttpResponse<byte[]> getBytes(String path, String range) {
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(uri(path)).GET();
            if (range != null) {
                request.header("Range", range);
            }
            return http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** multipart/form-data com um único arquivo, como o input type=file do navegador. */
    public HttpResponse<String> upload(String path, String part, String filename, String contentType, byte[] bytes) {
        String boundary = "----vitrify" + System.nanoTime();
        var body = new java.io.ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + part + "\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        body.writeBytes(bytes);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return send(withCsrf(HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))));
    }

    /** POST sem o header X-XSRF-TOKEN, para provar que o CSRF barra. */
    public HttpResponse<String> postWithoutCsrf(String path, String json) {
        return send(jsonRequest(path).POST(body(json)));
    }

    private HttpRequest.Builder jsonRequest(String path) {
        return HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json");
    }

    /** O que a SPA faz ao abrir: qualquer GET devolve o cookie XSRF-TOKEN. */
    public ApiClient primeCsrf() {
        get("/api/auth/me");
        return this;
    }

    public HttpResponse<String> login(String email, String password) {
        primeCsrf();
        return post("/api/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
    }

    public Optional<String> cookie(String name) {
        return cookies.getCookieStore().getCookies().stream()
                .filter(c -> c.getName().equals(name))
                .map(HttpCookie::getValue)
                .findFirst();
    }

    private HttpRequest.Builder withCsrf(HttpRequest.Builder builder) {
        cookie("XSRF-TOKEN").ifPresent(token -> builder.header("X-XSRF-TOKEN", token));
        return builder;
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) {
        try {
            return http.send(builder.header("Accept", "application/json, application/problem+json").build(),
                    HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private URI uri(String path) {
        return URI.create(baseUrl + path);
    }

    private static HttpRequest.BodyPublisher body(String json) {
        return HttpRequest.BodyPublishers.ofString(json);
    }
}
