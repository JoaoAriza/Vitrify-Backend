package com.joao.vitrify.showcase.video;

import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.Showcase;
import com.joao.vitrify.showcase.ShowcaseDtos.ShowcaseResponse;
import com.joao.vitrify.showcase.ShowcaseMapper;
import com.joao.vitrify.showcase.ShowcaseService;
import com.joao.vitrify.showcase.VideoStatus;
import java.util.UUID;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET …/video?variant=master|envio|poster — arquivos do vídeo pronto (o Spring atende Range,
 * então o player avança e volta sem baixar tudo). POST …/video — esta é a vitrine do vídeo: entra na fila.
 *
 * <p>Ver o vídeo aqui não é enviar: o envio ao cliente só depois de AMOSTRA_ACEITA (regra 10).
 */
@RestController
class VideoController {

    private static final MediaType MP4 = MediaType.parseMediaType("video/mp4");

    private final ShowcaseService showcases;
    private final VideoJobs jobs;
    private final VideoQueue queue;
    private final ShowcaseMapper mapper;
    private final Storage storage;

    VideoController(ShowcaseService showcases, VideoJobs jobs, VideoQueue queue, ShowcaseMapper mapper,
                    Storage storage) {
        this.showcases = showcases;
        this.jobs = jobs;
        this.queue = queue;
        this.mapper = mapper;
        this.storage = storage;
    }

    @GetMapping("/api/showcases/{id}/video")
    ResponseEntity<Resource> video(@PathVariable UUID id, @RequestParam(defaultValue = "envio") String variant) {
        Showcase showcase = showcases.get(id);
        if (!showcase.hasVideo()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Esta vitrine não tem vídeo. Clique em \"Gerar vídeo\" nela.");
        }
        if (showcase.getVideoStatus() != VideoStatus.PRONTO) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "O vídeo ainda não está pronto (status: " + showcase.getVideoStatus() + ").");
        }
        String path;
        MediaType type;
        String suffix;
        switch (variant) {
            case "envio" -> {
                path = showcase.getVideoSendPath();
                type = MP4;
                suffix = "-envio.mp4";
            }
            case "master" -> {
                path = showcase.getVideoMasterPath();
                if (path == null) {
                    throw new ApiException(HttpStatus.NOT_FOUND, "O master não fica guardado: ele é apagado "
                            + "assim que o vídeo fica pronto, para economizar espaço. Use o envio.");
                }
                type = MP4;
                suffix = "-master.mp4";
            }
            case "poster" -> {
                path = showcase.getVideoPosterPath();
                type = MediaType.IMAGE_JPEG;
                suffix = "-poster.jpg";
            }
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "Variante inválida: use master, envio ou poster.");
        }
        if (!storage.exists(path)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Arquivo do vídeo não encontrado no disco — regere o vídeo.");
        }
        return ResponseEntity.ok()
                .contentType(type)
                .cacheControl(CacheControl.noCache().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(showcase.getSlug() + suffix).build().toString())
                .body(new FileSystemResource(storage.resolve(path)));
    }

    @PostMapping("/api/showcases/{id}/video")
    ResponseEntity<ShowcaseResponse> request(@PathVariable UUID id) {
        Showcase showcase = jobs.request(id); // commita antes de entrar na fila
        queue.enqueue(id);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(mapper.toResponse(showcase));
    }
}
