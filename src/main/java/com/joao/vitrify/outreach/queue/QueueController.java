package com.joao.vitrify.outreach.queue;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Fila do dia (HANDOFF §6):
 * GET  /api/queue/today
 * POST /api/queue/today/generate | /start | /pause | /resume
 * POST /api/queue/items/{id}/skip | /replace | /move
 * POST /api/queue/pin/{clientId}       ("Enviar agora" / fixar: entra se houver vaga)
 * POST /api/queue/items/{id}/open      → {waUrl, pngUrl}; revalida a trava → 409 com o motivo
 * POST /api/queue/items/{id}/undo      (até 10 s depois do open)
 */
@RestController
@RequestMapping("/api/queue")
class QueueController {

    private final QueueService queue;

    QueueController(QueueService queue) {
        this.queue = queue;
    }

    @GetMapping("/today")
    QueueDtos.Today today() {
        return queue.today();
    }

    @PostMapping("/today/generate")
    QueueDtos.Today generate() {
        return queue.generate();
    }

    @PostMapping("/today/start")
    QueueDtos.Today start() {
        return queue.start();
    }

    @PostMapping("/today/pause")
    QueueDtos.Today pause() {
        return queue.pause();
    }

    @PostMapping("/today/resume")
    QueueDtos.Today resume() {
        return queue.resume();
    }

    @PostMapping("/items/{itemId}/skip")
    QueueDtos.Today skip(@PathVariable UUID itemId, @RequestBody(required = false) QueueDtos.SkipRequest request) {
        return queue.skip(itemId, request == null ? null : request.reason());
    }

    @PostMapping("/items/{itemId}/replace")
    QueueDtos.Today replace(@PathVariable UUID itemId) {
        return queue.replace(itemId);
    }

    @PostMapping("/items/{itemId}/move")
    QueueDtos.Today move(@PathVariable UUID itemId, @RequestBody QueueDtos.MoveRequest request) {
        return queue.move(itemId, request.position());
    }

    @PostMapping("/pin/{clientId}")
    QueueDtos.Item pin(@PathVariable UUID clientId) {
        return queue.pin(clientId);
    }

    @PostMapping("/items/{itemId}/open")
    QueueDtos.Opened open(@PathVariable UUID itemId) {
        return queue.open(itemId);
    }

    @PostMapping("/items/{itemId}/undo")
    QueueDtos.Today undo(@PathVariable UUID itemId) {
        return queue.undo(itemId);
    }
}
