package com.joao.vitrify.showcase.video;

import com.joao.vitrify.shared.storage.Storage;
import com.microsoft.playwright.PlaywrightException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Fila de vídeo (HANDOFF §4.4.1): executor de 1 thread — Chromium + FFmpeg pesam, e o
 * Playwright não é thread-safe. Entra a vitrine que o dono escolheu ("Gerar vídeo") e, no primeiro
 * contato com vídeo, a de quem entra na Fila do dia (VideoRequests); ao
 * subir o app, retoma as PENDENTE e ERRO com menos de 3 tentativas.
 *
 * <p>Gerar não é enviar: o vídeo vai para o cliente no primeiro contato só no jeito com vídeo
 * (Configurações); nos outros, só depois de AMOSTRA_ACEITA (regra 10).
 */
@Component
class VideoQueue implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(VideoQueue.class);

    private final VideoJobs jobs;
    private final VideoGenerator generator;
    private final Storage storage;
    private final VideoSettings settings;
    private final Set<UUID> queued = ConcurrentHashMap.newKeySet();
    private final ExecutorService thread = Executors.newSingleThreadExecutor(runnable -> {
        Thread t = new Thread(runnable, "video");
        t.setDaemon(true);
        return t;
    });

    VideoQueue(VideoJobs jobs, VideoGenerator generator, Storage storage, VideoSettings settings) {
        this.jobs = jobs;
        this.generator = generator;
        this.storage = storage;
        this.settings = settings;
    }

    @EventListener(ApplicationReadyEvent.class)
    void resumeOnBoot() {
        if (!settings.workerEnabled()) {
            return;
        }
        List<UUID> pending = jobs.resumable();
        if (!pending.isEmpty()) {
            log.info("Retomando {} vídeo(s) de vitrine pendente(s).", pending.size());
        }
        pending.forEach(this::enqueue);
    }

    /** Põe na fila (uma vez só por vitrine). */
    void enqueue(UUID showcaseId) {
        if (!settings.workerEnabled() || !queued.add(showcaseId)) {
            return;
        }
        thread.submit(() -> {
            try {
                process(showcaseId);
            } finally {
                queued.remove(showcaseId);
            }
        });
    }

    /** Gera agora, na thread atual. A fila chama na thread "video"; os testes chamam direto. */
    void process(UUID showcaseId) {
        Optional<VideoJobs.Job> claimed = jobs.claim(showcaseId);
        if (claimed.isEmpty()) {
            return;
        }
        VideoJobs.Job job = claimed.get();
        long start = System.nanoTime();
        try {
            VideoGenerator.Result result = generator.generate(job.html(), storage.resolve(job.dir()));
            jobs.succeed(job, result.durationMillis());
            log.info("Vídeo da vitrine {} pronto em {} s ({} s de vídeo, envio com {} KB).", showcaseId,
                    TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start), result.durationMillis() / 1000,
                    result.sendBytes() / 1024);
        } catch (RuntimeException e) {
            log.warn("Falha no vídeo da vitrine {}: {}", showcaseId, e.getMessage());
            jobs.fail(job, describe(e));
        }
    }

    private static String describe(RuntimeException e) {
        if (e instanceof VideoException) {
            return e.getMessage();
        }
        if (e instanceof PlaywrightException) {
            String first = String.valueOf(e.getMessage()).lines().findFirst().orElse("");
            return "Falha no navegador ao capturar a vitrine: " + first;
        }
        return "Erro inesperado: " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " — " + e.getMessage());
    }

    @Override
    public void destroy() throws InterruptedException {
        thread.submit(generator::releaseBrowser);
        thread.shutdown();
        if (!thread.awaitTermination(5, TimeUnit.SECONDS)) {
            // Vídeo no meio: fica GERANDO e o próximo boot marca como interrompido e refaz.
            thread.shutdownNow();
            FfmpegProcess.killAll();
        }
    }
}
