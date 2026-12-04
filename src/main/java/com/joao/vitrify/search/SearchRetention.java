package com.joao.vitrify.search;

import com.joao.vitrify.search.grid.GeocodingClient;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Retenção (HANDOFF §4.2 e §9): resultado do Google não importado sai depois de 30 dias.
 * Roda ao subir e a cada 6 h (e não às 3 da manhã: o PC costuma estar desligado).
 * known_place (só place_id + status) fica para sempre.
 */
@Component
class SearchRetention {

    private static final Logger log = LoggerFactory.getLogger(SearchRetention.class);

    private final SearchResultRepository results;
    private final GeocodingClient geocoding;
    private final WebChecks webChecks;
    private final Clock clock;

    SearchRetention(SearchResultRepository results, GeocodingClient geocoding, WebChecks webChecks, Clock clock) {
        this.results = results;
        this.geocoding = geocoding;
        this.webChecks = webChecks;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${app.search.retention-initial-delay:60s}",
            fixedDelayString = "${app.search.retention-every:6h}")
    @Transactional
    public void purge() {
        int deleted = results.deleteExpired(clock.instant());
        geocoding.purgeExpired(); // coordenadas do Geocoding: também 30 dias
        webChecks.purgeExpired(); // o que a verificação na web achou: 60 dias
        if (deleted > 0) {
            log.info("Retenção: {} resultado(s) do Google com mais de 30 dias apagado(s).", deleted);
        }
    }
}
