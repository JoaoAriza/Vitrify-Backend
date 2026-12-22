package com.joao.vitrify.shared.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.naming.CommunicationException;
import javax.naming.Context;
import javax.naming.NameNotFoundException;
import javax.naming.NamingException;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * O endereço ainda existe? Pergunta ao DNS se o domínio existe, sem abrir o site.
 *
 * <p>Só "domínio inexistente" (NXDOMAIN), confirmado por todos os servidores e com e sem "www.", é prova de
 * que o site saiu do ar: vou dizer isso ao dono do negócio, então não pode ser palpite. Página com erro,
 * servidor lento ou internet caída podem ser só do momento e ficam como {@link Answer#UNKNOWN}, que nunca
 * conta como fora do ar. Pergunta direto a servidores públicos porque o do provedor às vezes responde
 * com uma página dele no lugar do "não existe".
 */
@Component
public class SiteDns {

    public enum Answer { EXISTS, GONE, UNKNOWN }

    /** Por quanto tempo {@link #recent} repete a resposta em vez de perguntar de novo. */
    static final Duration REUSE = Duration.ofMinutes(10);
    /** Sem internet, não insiste a cada tela. */
    static final Duration AFTER_FAILURE = Duration.ofMinutes(1);
    private static final int THREADS = 8;
    private static final String FIRST_WAIT_MS = "1000";
    /** 1 s e depois 2 s: no máximo 3 s por servidor. */
    private static final String TRIES = "2";

    private record Known(Answer answer, Instant at) {
    }

    private final List<String> servers;
    private final Clock clock;
    private final Map<String, Known> known = new ConcurrentHashMap<>();
    private volatile Instant offlineAt = Instant.EPOCH;

    /** @param servers os servidores de DNS; vazio = desligado, tudo é UNKNOWN (vitrify-qa) */
    public SiteDns(@Value("${app.site-dns.servers:1.1.1.1,8.8.8.8}") List<String> servers, Clock clock) {
        this.servers = servers.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        this.clock = clock;
    }

    /** Pergunta agora. */
    public Answer check(String url) {
        String host = Urls.host(url).orElse(null);
        if (servers.isEmpty() || host == null || !host.contains(".") || host.matches("[0-9.]+")) {
            return Answer.UNKNOWN;
        }
        for (String server : servers) {
            for (String name : List.of(host, "www." + host)) {
                Answer answer = ask(server, name);
                if (answer != Answer.GONE) {
                    return answer;
                }
            }
        }
        return Answer.GONE;
    }

    /** Como {@link #check}, sem repetir a pergunta por alguns minutos: serve para telas que atualizam sozinhas. */
    public Answer recent(String url) {
        Instant now = clock.instant();
        Known before = known.get(url);
        if (before != null && now.isBefore(before.at().plus(before.answer() == Answer.UNKNOWN ? AFTER_FAILURE : REUSE))) {
            return before.answer();
        }
        if (now.isBefore(offlineAt.plus(AFTER_FAILURE))) {
            return Answer.UNKNOWN;
        }
        Answer answer = check(url);
        known.put(url, new Known(answer, now));
        return answer;
    }

    /**
     * Vários de uma vez, até o prazo: o que não deu tempo fica de fora do resultado. Se as primeiras perguntas
     * falham todas, é a internet ou um firewall, e para por aí.
     */
    public Map<String, Answer> checkAll(Collection<String> urls, Duration limit) {
        List<String> distinct = urls.stream().distinct().toList();
        if (distinct.isEmpty() || servers.isEmpty()) {
            return Map.of();
        }
        AtomicBoolean online = new AtomicBoolean();
        AtomicInteger failures = new AtomicInteger();
        ExecutorService threads = Executors.newFixedThreadPool(Math.min(THREADS, distinct.size()), task -> {
            Thread thread = new Thread(task, "dns");
            thread.setDaemon(true);
            return thread;
        });
        try {
            List<Future<Answer>> answers = threads.invokeAll(distinct.stream().map(url -> (Callable<Answer>) () -> {
                if (!online.get() && failures.get() >= THREADS) {
                    return Answer.UNKNOWN;
                }
                Answer answer = check(url);
                if (answer == Answer.UNKNOWN) {
                    failures.incrementAndGet();
                } else {
                    online.set(true);
                }
                return answer;
            }).toList(), limit.toMillis(), TimeUnit.MILLISECONDS);
            Map<String, Answer> found = new HashMap<>();
            for (int i = 0; i < distinct.size(); i++) {
                if (answers.get(i).state() == Future.State.SUCCESS) {
                    found.put(distinct.get(i), answers.get(i).resultNow());
                }
            }
            return found;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Map.of();
        } finally {
            threads.shutdownNow();
        }
    }

    private Answer ask(String server, String name) {
        Hashtable<String, String> env = new Hashtable<>();
        env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.dns.DnsContextFactory");
        env.put(Context.PROVIDER_URL, "dns://" + server);
        env.put("com.sun.jndi.dns.timeout.initial", FIRST_WAIT_MS);
        env.put("com.sun.jndi.dns.timeout.retries", TRIES);
        try {
            DirContext dns = new InitialDirContext(env);
            try {
                dns.getAttributes(name, new String[] {"A"}); // vazio = existe, só não tem esse registro
                return Answer.EXISTS;
            } finally {
                dns.close();
            }
        } catch (NameNotFoundException e) {
            return Answer.GONE;
        } catch (CommunicationException e) {
            offlineAt = clock.instant();
            return Answer.UNKNOWN;
        } catch (NamingException e) {
            return Answer.UNKNOWN;
        }
    }
}
