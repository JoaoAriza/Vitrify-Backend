package com.joao.vitrify.outreach.queue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** O que a tela da Fila do dia recebe. */
final class QueueDtos {

    private QueueDtos() {
    }

    /**
     * GET /api/queue/today.
     *
     * @param status        null = a fila de hoje ainda não foi gerada (sai às generatesAt)
     * @param nextAllowedAt quando o intervalo mínimo libera o próximo primeiro contato
     * @param nextReleaseAt quando o próximo item deve ser liberado ("próximo em 2:13")
     */
    record Today(
            LocalDate date,
            DailyQueue.Status status,
            Instant generatedAt,
            Instant startedAt,
            LocalTime generatesAt,
            String ownerTimeZone,
            long sentToday,
            int dailyCap,
            int configuredCap,
            boolean brakeActive,
            String brakeReason,
            Instant nextAllowedAt,
            Instant nextReleaseAt,
            List<Item> items,
            List<Review> review) {
    }

    /**
     * Um item da fila, com a prévia do que sai (mensagem + PNG) e a janela do cliente.
     *
     * @param pngUrl         a imagem que vai junto (null quando vai só texto)
     * @param windowOpen     a janela do cliente está aberta agora (e eu disponível)
     * @param windowClosesAt quando a janela aberta agora fecha
     * @param windowOpensAt  se fechada: a próxima abertura (null = nenhuma na próxima semana)
     * @param openingHours   a janela é o horário de funcionamento do cadastro (false = a janela padrão)
     * @param blockers       o que impede o envio deste cliente (além do limite/intervalo do dia)
     * @param contactId      envio registrado (ENVIADO), para o "desfazer"
     * @param followUp       frase de benefícios para depois da imagem (null sem template ou só texto)
     * @param textOnly       primeiro contato sem imagem: a mensagem pede para mandar o vídeo
     */
    record Item(
            UUID id,
            UUID clientId,
            String businessName,
            String category,
            String city,
            String countryCode,
            String locale,
            String clientTimeZone,
            QueueItem.Status status,
            QueueItem.Reason reason,
            int position,
            int postponeCount,
            int priorityScore,
            Instant releasedAt,
            Instant sentAt,
            String skipReason,
            String message,
            UUID showcaseId,
            String pngUrl,
            boolean windowOpen,
            Instant windowClosesAt,
            Instant windowOpensAt,
            boolean openingHours,
            List<String> blockers,
            UUID contactId,
            Instant undoUntil,
            String followUp,
            boolean textOnly) {
    }

    /** Adiado 3 vezes: saiu da seleção automática; só volta se eu fixar. */
    record Review(UUID clientId, String businessName, String category, String city, int postponeCount) {
    }

    /**
     * POST /api/queue/items/{id}/open: abrir waUrl, colar o PNG, "desfazer" até undoUntil; depois
     * da imagem, copiar followUp (a frase de benefícios; null sem template). Só texto: sem PNG e sem frase.
     */
    record Opened(
            UUID contactId,
            UUID itemId,
            String waUrl,
            String pngUrl,
            String message,
            String locale,
            Instant sentAt,
            Instant undoUntil,
            String followUp,
            boolean textOnly) {
    }

    record SkipRequest(String reason) {
    }

    record MoveRequest(int position) {
    }
}
