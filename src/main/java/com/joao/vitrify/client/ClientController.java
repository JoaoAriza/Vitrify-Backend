package com.joao.vitrify.client;

import com.joao.vitrify.client.ClientDtos.ClientRequest;
import com.joao.vitrify.client.ClientDtos.ClientResponse;
import com.joao.vitrify.client.ClientDtos.ClientSummary;
import com.joao.vitrify.client.ClientDtos.PageResponse;
import com.joao.vitrify.client.photo.ClientPhotoService;
import com.joao.vitrify.client.photo.PhotoProcessor;
import com.joao.vitrify.shared.error.ApiException;
import jakarta.validation.Valid;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/clients")
class ClientController {

    private final ClientService clients;
    private final ClientPhotoService photos;
    private final ClientFolders folders;

    ClientController(ClientService clients, ClientPhotoService photos, ClientFolders folders) {
        this.clients = clients;
        this.photos = photos;
        this.folders = folders;
    }

    /** since/until (ISO-8601, ex.: 2026-12-05T03:00:00Z): no status atual desde [since, until). */
    @GetMapping
    PageResponse<ClientSummary> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) ClientStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant since,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant until,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return clients.list(q, status, since, until, page, size);
    }

    @PostMapping
    ResponseEntity<ClientResponse> create(@Valid @RequestBody ClientRequest request) {
        ClientResponse created = clients.create(request);
        return ResponseEntity.created(URI.create("/api/clients/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    ClientResponse get(@PathVariable UUID id) {
        return clients.get(id);
    }

    @PutMapping("/{id}")
    ClientResponse update(@PathVariable UUID id, @Valid @RequestBody ClientRequest request) {
        ClientResponse updated = clients.update(id, request);
        folders.sync(id); // mudou o nome: a pasta dele no storage acompanha
        return updated;
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        clients.delete(id);
    }

    // ── Foto ──────────────────────────────────────────────────────────────────

    @PostMapping(path = "/{id}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ClientResponse uploadPhoto(@PathVariable UUID id, @RequestPart("photo") MultipartFile photo) throws IOException {
        // O limite do multipart é o dos vídeos (200 MB): a foto grande é barrada antes de ir para a memória.
        if (photo.getSize() > PhotoProcessor.MAX_BYTES) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "A foto pode ter no máximo 5 MB.",
                    Map.of("photo", "A foto pode ter no máximo 5 MB."));
        }
        photos.upload(id, photo.getBytes());
        return clients.get(id);
    }

    @DeleteMapping("/{id}/photo")
    ClientResponse removePhoto(@PathVariable UUID id) {
        photos.remove(id);
        return clients.get(id);
    }

    /** Sem "produces": com ele, o 404 (ProblemDetail em JSON) viraria 406 para quem pede JSON. */
    @GetMapping("/{id}/photo")
    ResponseEntity<byte[]> photo(@PathVariable UUID id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .contentType(MediaType.IMAGE_JPEG)
                .body(photos.load(id));
    }
}
