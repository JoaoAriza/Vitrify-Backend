package com.joao.vitrify.showcase.video;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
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
    record Job(UUID showcaseId, String clientFolder, int version, String html) {

        String dir() {
            return videoDir(clientFolder, version);
        }
    }

    /** Um vídeo por versão, então um trio de arquivos por pasta de versão. */
    private static String videoDir(String clientFolder, int version) {
        return Storage.VIDEOS + "/" + clientFolder + "/v" + version;
    }

    private final ClientRepository clients;
    private final ShowcaseRepository showcases;
    private final Storage storage;

    VideoJobs(ClientRepository clients, ShowcaseRepository showcases, Storage storage) {
        this.clients = clients;
        this.showcases = showcases;
        this.storage = storage;
    }

    /**
     * Pega o vídeo para gerar (→ GERANDO). Vazio se não há o que fazer: o dono trocou de vitrine
     * enquanto esta esperava na fila, já está pronto, já está sendo gerado, ou a versão já foi
     * substituída por outra mais nova.
     */
    @Transactional
    Optional<Job> claim(UUID showcaseId) {
        // Trava o cliente, como o request: trocar de vitrine e começar a gerar não se cruzam.
        Client client = showcases.findClientId(showcaseId).flatMap(clients::findByIdForUpdate).orElse(null);
        if (client == null) {
            return Optional.empty();
        }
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
        return Optional.of(new Job(s.getId(), client.getFolder(), s.getVersion(), s.getHtml()));
    }

    @Transactional
    void succeed(Job job, long durationMillis) {
        Showcase s = findOrClean(job);
        if (s == null) {
            return;
        }
        s.videoReady(job.dir() + "/" + VideoGenerator.MASTER, job.dir() + "/" + VideoGenerator.SEND,
                job.dir() + "/" + VideoGenerator.POSTER, durationMillis);
    }

    @Transactional
    void fail(Job job, String error) {
        Showcase s = findOrClean(job);
        if (s != null) {
            s.videoFailed(error);
        }
    }

    /** Nulo se o cliente foi excluído durante a geração: o que o gerador gravou não fica órfão no disco. */
    private Showcase findOrClean(Job job) {
        Showcase s = showcases.findById(job.showcaseId()).orElse(null);
        if (s == null) {
            storage.deleteQuietly(Storage.VIDEOS + "/" + job.clientFolder());
        }
        return s;
    }

    /**
     * "Gerar vídeo" (POST …/video): esta é a vitrine que o dono escolheu. Serve também para tentar
     * de novo e para gerar outra vez. Uma por versão: se outro modelo da mesma versão tinha o
     * vídeo, ele perde (e os arquivos saem do disco).
     */
    @Transactional
    Showcase request(UUID showcaseId) {
        Client client = showcases.findClientId(showcaseId).flatMap(clients::findByIdForUpdate)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Vitrine não encontrada."));
        int version = showcases.maxVersion(client.getId());
        List<Showcase> latest = showcases.findByClientIdAndVersion(client.getId(), version);
        Showcase chosen = latest.stream().filter(s -> s.getId().equals(showcaseId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT,
                        "Existe uma versão mais nova desta vitrine; gere o vídeo a partir dela."));
        if (latest.stream().anyMatch(s -> s.getVideoStatus() == VideoStatus.GERANDO)) {
            throw new ApiException(HttpStatus.CONFLICT, chosen.getVideoStatus() == VideoStatus.GERANDO
                    ? "O vídeo já está sendo gerado."
                    : "O vídeo de outro modelo está sendo gerado agora. Espere terminar para trocar.");
        }
        List<Showcase> replaced = latest.stream().filter(s -> s != chosen && s.hasVideo()).toList();
        if (!replaced.isEmpty()) {
            replaced.forEach(Showcase::dropVideo);
            storage.deleteAfterCommit(videoDir(client.getFolder(), version));
        }
        chosen.requestVideo();
        return chosen;
    }

    /**
     * O pedido da Fila do dia (primeiro contato com vídeo): como {@link #request}, mas só quando
     * nenhum modelo da versão mais nova tem vídeo, e sem lançar — a fila não pode cair por causa
     * de um vídeo. Falso se não pediu: já tem vídeo, a vitrine não é da versão mais nova, ou sumiu.
     */
    @Transactional
    boolean requestIfMissing(UUID showcaseId) {
        Client client = showcases.findClientId(showcaseId).flatMap(clients::findByIdForUpdate).orElse(null);
        if (client == null) {
            return false;
        }
        List<Showcase> latest = showcases.findByClientIdAndVersion(client.getId(), showcases.maxVersion(client.getId()));
        Showcase chosen = latest.stream().filter(s -> s.getId().equals(showcaseId)).findFirst().orElse(null);
        if (chosen == null || latest.stream().anyMatch(Showcase::hasVideo)) {
            return false;
        }
        chosen.requestVideo();
        return true;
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
