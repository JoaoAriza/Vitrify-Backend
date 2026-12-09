package com.joao.vitrify.showcase.video;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.Showcase;
import com.joao.vitrify.showcase.ShowcaseRepository;
import com.joao.vitrify.showcase.VideoStatus;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Limpeza dos vídeos (dez/2026: com o primeiro contato com vídeo são ~20 por dia, ~23 MB cada).
 * <ul>
 *   <li><b>Quem saiu do funil</b> — recusou, sem resposta, sem WhatsApp ou está no "não contatar" —
 *       há mais de {@link #GRACE}: os arquivos do vídeo saem do disco, e a vitrine volta a "sem
 *       vídeo", com a data (a tela explica). Se o cliente voltar, "Gerar vídeo" faz de novo, igual:
 *       mesmo HTML = mesmo vídeo.</li>
 *   <li><b>Vídeos de antes da mudança que ainda guardam o master.mp4</b>: sai o master (os novos
 *       já nascem sem; ver {@link VideoGenerator}).</li>
 * </ul>
 * O dia de folga, contado da última novidade do cliente (envio, resposta, nota, resultado, "não
 * contatar"), cobre o clique errado em "Recusou". O vídeo sendo gerado agora (GERANDO) fica.
 *
 * <p>Cada vídeo na sua transação curta, com o cliente travado, como o pedido e a thread de vídeo:
 * a limpeza nunca apaga a pasta de um vídeo que está sendo escrito. Roda ao subir e de hora em hora,
 * como o "sem resposta" (o PC pode ter ficado desligado).
 */
@Component
public class VideoCleanup {

    /** Quanto tempo depois da última novidade de quem saiu do funil o vídeo dele é apagado. */
    static final Duration GRACE = Duration.ofDays(1);

    /** O que uma rodada apagou. */
    public record Result(int masters, int videos) {
    }

    private static final Logger log = LoggerFactory.getLogger(VideoCleanup.class);

    private final JdbcClient jdbc;
    private final ClientRepository clients;
    private final ShowcaseRepository showcases;
    private final Storage storage;
    private final TransactionTemplate tx;
    private final Clock clock;

    VideoCleanup(JdbcClient jdbc, ClientRepository clients, ShowcaseRepository showcases, Storage storage,
                 PlatformTransactionManager transactions, Clock clock) {
        this.jdbc = jdbc;
        this.clients = clients;
        this.showcases = showcases;
        this.storage = storage;
        this.tx = new TransactionTemplate(transactions);
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${app.video.cleanup-initial-delay:90s}",
            fixedDelayString = "${app.video.cleanup-every:1h}")
    public void scheduled() {
        Result result = run();
        if (result.masters() > 0 || result.videos() > 0) {
            log.info("Limpeza de vídeos: {} de quem saiu do funil e {} master(s) de vídeos antigos.",
                    result.videos(), result.masters());
        }
    }

    public Result run() {
        Instant now = clock.instant();
        int videos = 0;
        for (UUID id : outOfFunnel(now.minus(GRACE))) {
            if (Boolean.TRUE.equals(tx.execute(status -> discard(id, now)))) {
                videos++;
            }
        }
        int masters = 0;
        for (UUID id : withMaster()) {
            if (Boolean.TRUE.equals(tx.execute(status -> dropMaster(id)))) {
                masters++;
            }
        }
        return new Result(masters, videos);
    }

    private List<UUID> outOfFunnel(Instant cutoff) {
        return jdbc.sql("""
                        select s.id from showcase s
                        join client c on c.id = s.client_id
                        where s.video_status in ('PENDENTE', 'PRONTO', 'ERRO')
                          and (c.status in ('RECUSOU', 'SEM_RESPOSTA', 'SEM_WHATSAPP')
                               or exists (select 1 from do_not_contact d
                                          where d.phone_e164 = c.phone_e164 or d.place_id = c.place_id))
                          and greatest(c.updated_at,
                                (select max(a.sent_at) from contact_attempt a where a.client_id = c.id and not a.undone),
                                (select max(e.at) from client_event e where e.client_id = c.id),
                                (select max(o.decided_at) from outcome o where o.client_id = c.id),
                                (select max(d.created_at) from do_not_contact d
                                 where d.phone_e164 = c.phone_e164 or d.place_id = c.place_id)) < :cutoff""")
                .param("cutoff", Timestamp.from(cutoff))
                .query(UUID.class)
                .list();
    }

    private List<UUID> withMaster() {
        return jdbc.sql("select id from showcase where video_status = 'PRONTO' and video_master_path is not null")
                .query(UUID.class)
                .list();
    }

    private boolean discard(UUID showcaseId, Instant now) {
        Client client = lockClient(showcaseId);
        Showcase s = client == null ? null : showcases.findById(showcaseId).orElse(null);
        if (s == null || !s.hasVideo() || s.getVideoStatus() == VideoStatus.GERANDO) {
            return false;
        }
        storage.deleteAfterCommit(VideoJobs.videoDir(client.getFolder(), s.getVersion()));
        s.discardVideo(now);
        return true;
    }

    private boolean dropMaster(UUID showcaseId) {
        Client client = lockClient(showcaseId);
        Showcase s = client == null ? null : showcases.findById(showcaseId).orElse(null);
        if (s == null || s.getVideoStatus() != VideoStatus.PRONTO || s.getVideoMasterPath() == null) {
            return false;
        }
        storage.deleteAfterCommit(s.getVideoMasterPath());
        s.dropMaster();
        return true;
    }

    /** Trava o cliente antes de ler a vitrine: gerar e apagar o mesmo vídeo nunca se cruzam. */
    private Client lockClient(UUID showcaseId) {
        return showcases.findClientId(showcaseId).flatMap(clients::findByIdForUpdate).orElse(null);
    }
}
