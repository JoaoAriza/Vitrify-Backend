package com.joao.vitrify.outreach.queue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Com o app rodando: gera a fila no horário (07:00), fecha o dia à meia-noite e libera o
 * próximo item na hora certa, mesmo sem a tela aberta. Sem ele (app fechado, PC dormindo)
 * nada se perde — a próxima abertura da tela faz o mesmo, liberando um por vez.
 *
 * <p>Desligado nos testes ({@code app.queue.scheduler-enabled=false}): lá o relógio é parado
 * e cada chamada à API faz a manutenção.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "app.queue.scheduler-enabled", havingValue = "true", matchIfMissing = true)
class QueueScheduler {

    private static final Logger log = LoggerFactory.getLogger(QueueScheduler.class);

    private final QueueService queue;

    QueueScheduler(QueueService queue) {
        this.queue = queue;
    }

    @Scheduled(initialDelayString = "${app.queue.tick-ms:15000}", fixedDelayString = "${app.queue.tick-ms:15000}")
    void tick() {
        try {
            queue.background();
        } catch (RuntimeException e) {
            // Um erro aqui não pode derrubar o agendador: a próxima rodada tenta de novo.
            log.warn("Fila do dia: manutenção falhou ({}); tenta de novo na próxima rodada.", e.toString());
        }
    }
}
