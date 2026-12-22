package com.joao.vitrify.search;

import com.joao.vitrify.outreach.phone.PhoneNumbers;
import com.joao.vitrify.shared.web.SiteDns;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * "Site fora do ar": o link da ficha do Google leva a um domínio que não existe mais ({@link SiteDns}). Contava
 * como "tem site" e saía da lista; é o contrário: já teve site, já quis um, e o Google manda gente para um erro.
 *
 * <p>Confere no fim de toda busca, antes de ela aparecer como concluída, e de tempos em tempos os resultados
 * guardados (domínio vence e domínio volta). Não gasta cota: é só DNS.
 */
@Component
class DeadSites {

    /** De quanto em quanto tempo o mesmo resultado é conferido de novo. */
    static final Duration AGAIN = Duration.ofDays(3);
    /** Uma busca de 60 leva 1 ou 2 s; o que não couber fica para a conferência dos guardados. */
    private static final Duration SEARCH_LIMIT = Duration.ofSeconds(20);
    private static final Duration SWEEP_LIMIT = Duration.ofMinutes(5);
    private static final int CHUNK = 500;

    private static final Logger log = LoggerFactory.getLogger(DeadSites.class);

    private final SearchResultRepository results;
    private final SearchRepository searches;
    private final WebChecks webChecks;
    private final SiteDns dns;
    private final PhoneNumbers phones;
    private final Clock clock;
    private final TransactionTemplate tx;

    DeadSites(SearchResultRepository results, SearchRepository searches, WebChecks webChecks, SiteDns dns,
              PhoneNumbers phones, Clock clock, PlatformTransactionManager transactions) {
        this.results = results;
        this.searches = searches;
        this.webChecks = webChecks;
        this.dns = dns;
        this.phones = phones;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
    }

    /** Nunca lança: sem DNS, a busca sai como antes. */
    void checkSearch(UUID searchId) {
        try {
            check(results.findBySearchIdOrderByScoreDescDisplayNameAsc(searchId), SEARCH_LIMIT);
        } catch (RuntimeException e) {
            log.warn("Busca {}: não deu para conferir os sites fora do ar ({})", searchId, e.toString());
        }
    }

    /** Fora da thread do agendador: na primeira vez são milhares, e a Fila do dia usa a mesma. */
    @Async
    @Scheduled(initialDelayString = "${app.search.dead-sites-initial-delay:75s}",
            fixedDelayString = "${app.search.dead-sites-every:6h}")
    public void scheduled() {
        try {
            int dead = sweep();
            if (dead > 0) {
                log.info("Sites fora do ar: {} resultado(s) guardado(s) marcado(s) agora.", dead);
            }
        } catch (RuntimeException e) {
            log.warn("Não deu para conferir os sites fora do ar dos resultados guardados ({})", e.toString());
        }
    }

    /** @return quantos passaram a "fora do ar" */
    int sweep() {
        return check(results.findSitesToCheck(clock.instant().minus(AGAIN)), SWEEP_LIMIT);
    }

    private int check(List<SearchResult> rows, Duration limit) {
        List<SearchResult> withSite = rows.stream()
                .filter(r -> r.googleKind() == LeadScore.WebsiteKind.SITE || r.isSiteDead()).toList();
        long end = System.nanoTime() + limit.toNanos();
        int dead = 0;
        // Guarda a cada parte: os milhares da primeira vez levam minutos, e o app pode ser fechado no meio.
        for (int from = 0; from < withSite.size(); from += CHUNK) {
            Duration left = Duration.ofNanos(end - System.nanoTime());
            if (!left.isPositive()) {
                break;
            }
            List<SearchResult> part = withSite.subList(from, Math.min(withSite.size(), from + CHUNK));
            Map<String, SiteDns.Answer> answers = dns.checkAll(
                    part.stream().map(SearchResult::getWebsiteUri).toList(), left);
            List<UUID> known = part.stream()
                    .filter(r -> answers.getOrDefault(r.getWebsiteUri(), SiteDns.Answer.UNKNOWN) != SiteDns.Answer.UNKNOWN)
                    .map(SearchResult::getId).toList();
            if (known.isEmpty()) {
                break; // sem internet
            }
            dead += tx.execute(status -> save(known, answers));
        }
        return dead;
    }

    private int save(List<UUID> ids, Map<String, SiteDns.Answer> answers) {
        Instant now = clock.instant();
        int dead = 0;
        for (SearchResult r : results.findAllById(ids)) {
            boolean gone = answers.get(r.getWebsiteUri()) == SiteDns.Answer.GONE;
            if (r.siteChecked(gone, now)) {
                reclassify(r);
                dead += gone ? 1 : 0;
            }
        }
        return dead;
    }

    /**
     * Na hora de importar: o link pode ter mudado no Google desde a busca, ou o domínio ter voltado.
     *
     * @param onGoogle o link que a ficha tem agora (null = tiraram)
     * @return o que a ficha diz agora: continua fora do ar, ficou sem site ou tem um que existe
     */
    LeadScore.WebsiteKind recheck(UUID resultId, String onGoogle) {
        boolean site = LeadScore.classify(onGoogle) == LeadScore.WebsiteKind.SITE;
        SiteDns.Answer answer = site ? dns.check(onGoogle) : null;
        return tx.execute(status -> {
            SearchResult r = results.findById(resultId).orElseThrow();
            boolean same = onGoogle != null && onGoogle.equals(r.getWebsiteUri());
            r.linkOnGoogle(onGoogle);
            // Sem resposta do DNS, o mesmo link continua como estava; um link novo, na dúvida, é site.
            r.siteChecked(answer == SiteDns.Answer.GONE || same && answer == SiteDns.Answer.UNKNOWN, clock.instant());
            reclassify(r);
            return r.googleKind();
        });
    }

    private void reclassify(SearchResult r) {
        String country = searches.findById(r.getSearchId()).orElseThrow().getCountryCode();
        r.classify(webChecks.find(List.of(r.getPlaceId())).get(r.getPlaceId()),
                phones.inspect(r.getPhoneInternational(), country));
    }
}
