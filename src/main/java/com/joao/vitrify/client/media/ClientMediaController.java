package com.joao.vitrify.client.media;

import com.joao.vitrify.client.ClientDtos.ClientResponse;
import com.joao.vitrify.client.ClientService;
import java.time.Duration;
import java.util.UUID;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * POST   /api/clients/{id}/media?slot=HERO|GALLERY   (multipart "file": foto ou vídeo)
 * DELETE /api/clients/{id}/media/{mediaId}
 * GET    /api/clients/{id}/media/{mediaId}[/poster]  (o arquivo re-encodado; vídeo com Range)
 *
 * <p>Os envios e remoções devolvem o cadastro inteiro (com a lista de mídia atualizada).
 */
@RestController
@RequestMapping("/api/clients/{clientId}/media")
class ClientMediaController {

    private final ClientMediaService media;
    private final ClientService clients;

    ClientMediaController(ClientMediaService media, ClientService clients) {
        this.media = media;
        this.clients = clients;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ClientResponse upload(@PathVariable UUID clientId, @RequestParam ClientMedia.Slot slot,
                          @RequestPart("file") MultipartFile file) {
        media.upload(clientId, slot, file);
        return clients.get(clientId);
    }

    @DeleteMapping("/{mediaId}")
    ClientResponse remove(@PathVariable UUID clientId, @PathVariable UUID mediaId) {
        media.remove(clientId, mediaId);
        return clients.get(clientId);
    }

    @GetMapping("/{mediaId}")
    ResponseEntity<Resource> file(@PathVariable UUID clientId, @PathVariable UUID mediaId) {
        return serve(media.load(clientId, mediaId, false));
    }

    @GetMapping("/{mediaId}/poster")
    ResponseEntity<Resource> poster(@PathVariable UUID clientId, @PathVariable UUID mediaId) {
        return serve(media.load(clientId, mediaId, true));
    }

    /**
     * Resource: o Spring responde Range (206) sozinho — o &lt;video&gt; do navegador pede pedaços.
     * O arquivo de um id nunca muda (trocar = id novo), então pode ficar em cache.
     */
    private static ResponseEntity<Resource> serve(ClientMediaService.Stored stored) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
                .contentType(MediaType.parseMediaType(stored.contentType()))
                .body(new FileSystemResource(stored.path()));
    }
}
