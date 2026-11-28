package com.joao.vitrify.showcase.video;

import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.Showcase;
import com.joao.vitrify.showcase.ShowcaseRepository;
import com.joao.vitrify.showcase.VideoStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Transições de status do vídeo, cada uma na sua transação curta (a geração leva minutos). */
@Service
class VideoJobs {

    /** O que a thread de vídeo precisa para trabalhar sem segurar transação. */
    record Job(UUID showcaseId, UUID clientId, int version, String html) {

        String dir() {
            return Storage.VIDEOS + "/" + clientId + "/v" + version;
        }
    }

    private final ShowcaseRepository showcases;
    private final Storage storage;

    VideoJobs(ShowcaseRepository showcases, Storage storage) {
        this.showcases = showcases;
        this.storage = storage;
    }

    /**
     * Pega o vídeo para gerar (→ GERANDO). Vazio se não há o que fazer: vitrine sem vídeo, já
     * pronto, já sendo gerado, ou de uma versão que já foi substituída por outra mais nova.
     */
    @Transactional
    Optional<Job> claim(UUID showcaseId) {
        Showcase s = showcases.findById(showcaseId).orElse(null);
        if (s == null || !s.hasVideo()) {
            return Optional.empty();
        }
        if (s.getVideoStatus() != VideoStatus.PENDENTE && s.getVideoStatus() != VideoStatus.ERRO) {
            return Optional.empty();
        }
        if (s.getVersion() != showcases.maxVersion(s.getClientId())) {
            return Optional.empty();
        }
        s.startVideo();
        return Optional.of(new Job(s.getId(), s.getClientId(), s.getVersion(), s.getHtml()));
    }

    @Transactional
    void succeed(Job job, long durationMillis) {
        Showcase s = showcases.findById(job.showcaseId()).orElse(null);
        if (s == null) {
            // Cliente excluído durante a geração: não deixa o vídeo órfão no disco.
            storage.deleteQuietly(job.dir());
            return;
        }
        s.videoReady(job.dir() + "/" + VideoGenerator.MASTER, job.dir() + "/" + VideoGenerator.SEND,
                job.dir() + "/" + VideoGenerator.POSTER, durationMillis);
    }

    @Transactional
    void fail(UUID showcaseId, String error) {
        showcases.findById(showcaseId).ifPresent(s -> s.videoFailed(error));
    }

    /** "Regerar vídeo" (POST …/video/regenerate). */
    @Transactional
    Showcase reset(UUID showcaseId) {
        Showcase s = showcases.findById(showcaseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Vitrine não encontrada."));
        if (!s.hasVideo()) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Esta vitrine não tem vídeo: o vídeo é só do modelo preferido do cliente.");
        }
        if (s.getVideoStatus() == VideoStatus.GERANDO) {
            throw new ApiException(HttpStatus.CONFLICT, "O vídeo já está sendo gerado.");
        }
        if (s.getVersion() != showcases.maxVersion(s.getClientId())) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Existe uma versão mais nova desta vitrine; gere o vídeo a partir dela.");
        }
        s.resetVideo();
        return s;
    }

    /** No boot (§4.4.1): interrompidos viram ERRO e voltam com PENDENTE/ERRO de menos de 3 tentativas. */
    @Transactional
    List<UUID> resumable() {
        showcases.markInterrupted(VideoStatus.GERANDO, VideoStatus.ERRO,
                "Interrompido: o app foi encerrado durante a geração.");
        return showcases.findResumableVideos(List.of(VideoStatus.PENDENTE, VideoStatus.ERRO),
                VideoSettings.MAX_ATTEMPTS);
    }
}
