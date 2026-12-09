package com.joao.vitrify.showcase.video;

import com.joao.vitrify.showcase.ShowcaseService;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Pedir o vídeo de fora deste pacote: a Fila do dia, no primeiro contato com vídeo (Configurações),
 * pede o de cada cliente que entra nela, para ele estar pronto na hora do envio.
 */
@Service
public class VideoRequests {

    private final ShowcaseService showcases;
    private final VideoJobs jobs;
    private final VideoQueue queue;

    VideoRequests(ShowcaseService showcases, VideoJobs jobs, VideoQueue queue) {
        this.showcases = showcases;
        this.jobs = jobs;
        this.queue = queue;
    }

    /**
     * Pede o vídeo da vitrine que vai no primeiro contato deste cliente, se nenhum modelo da versão
     * mais nova tem vídeo ainda. Com vídeo (pendente, gerando, pronto ou com erro) não faz nada: o
     * erro o dono refaz na aba Vitrines. Não lança: roda dentro da transação da fila.
     *
     * @return se pediu agora
     */
    public boolean requestForFirstContact(UUID clientId) {
        return showcases.defaultForContact(clientId)
                .filter(showcase -> jobs.requestIfMissing(showcase.getId()))
                .map(showcase -> {
                    // A thread do vídeo só pode começar depois do commit: ela precisa ver o PENDENTE.
                    afterCommit(() -> queue.enqueue(showcase.getId()));
                    return true;
                })
                .orElse(false);
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
