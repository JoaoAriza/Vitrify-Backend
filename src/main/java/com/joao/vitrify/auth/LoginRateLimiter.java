package com.joao.vitrify.auth;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

/**
 * 5 tentativas de login por minuto por IP (Bucket4j). Conta toda tentativa, certa ou errada:
 * a 6ª no mesmo minuto é recusada antes mesmo de conferir a senha.
 *
 * <p>Na prática é um limite global: o app só escuta em 127.0.0.1 e, em dev, tudo chega pelo
 * proxy do Vite — o IP é sempre o mesmo. X-Forwarded-For é ignorado de propósito (forjável).
 * O mapa não cresce sem limite pelo mesmo motivo: só o loopback alcança o servidor.
 */
@Component
public class LoginRateLimiter {

    static final int MAX_ATTEMPTS = 5;
    static final Duration WINDOW = Duration.ofMinutes(1);

    private final ConcurrentMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    /** Consome uma tentativa; lança 429 se o IP já usou as 5 do minuto. */
    void consume(String clientIp) {
        ConsumptionProbe probe = buckets.computeIfAbsent(clientIp, ip -> newBucket()).tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            long nanos = probe.getNanosToWaitForRefill();
            long seconds = Math.max(1, (nanos + 999_999_999L) / 1_000_000_000L); // arredonda para cima
            throw new TooManyLoginAttemptsException(seconds);
        }
    }

    /** Zera os contadores. Existe para os testes de integração não interferirem entre si. */
    public void reset() {
        buckets.clear();
    }

    private static Bucket newBucket() {
        return Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(MAX_ATTEMPTS).refillIntervally(MAX_ATTEMPTS, WINDOW).build())
                .build();
    }
}
