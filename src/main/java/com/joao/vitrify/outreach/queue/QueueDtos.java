package com.joao.vitrify.outreach.queue;

import com.joao.vitrify.settings.FirstContactMode;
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
     * @param nextAllowedAt quando o intervalo mínimo e o limite por hora liberam o próximo primeiro contato
     * @param hourlyCap     limite por hora (0 = sem)
     * @param hourlyLimited quem segura o próximo é o limite por hora, não o intervalo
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
            int hourlyCap,
            boolean hourlyLimited,
            Instant nextReleaseAt,
            List<Item> items,
            List<Review> review) {
    }

    /**
     * Um item da fila, com a prévia do que sai (mensagem + a mídia) e a janela do cliente.
     *
     * @param pngUrl           a imagem que vai junto (só no jeito com imagem)
     * @param videoUrl         o vídeo que vai junto (só no jeito com vídeo, e com ele pronto)
     * @param videoPosterUrl   a miniatura desse vídeo
     * @param windowOpen       a janela do cliente está aberta agora (e eu disponível)
     * @param windowClosesAt   quando a janela aberta agora fecha
     * @param windowOpensAt    se fechada: a próxima abertura (null = nenhuma na próxima semana)
     * @param openingHours     a janela é o horário de funcionamento do cadastro (false = a janela padrão)
     * @param blockers         o que impede o envio deste cliente (além do limite/intervalo do dia); no
     *                         jeito com vídeo, também o vídeo ainda sendo gerado ou que falhou
     * @param contactId        envio registrado (ENVIADO), para o "desfazer"
     * @param followUp         frase de benefícios para depois da mídia (null sem template ou só texto)
     * @param firstContactMode de que jeito sai (ou saiu, se ENVIADO) o primeiro contato
     * @param deadSite         a mensagem avisa que este site não abre mais ("padaria.com.br"; null = não é o caso)
     * @param googleHoursMissing a mensagem avisa que a ficha do Google está sem horário
     * @param googleMapsUri    a ficha dele, para conferir antes de enviar (null = cadastrado à mão)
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
            String videoUrl,
            String videoPosterUrl,
            boolean windowOpen,
            Instant windowClosesAt,
            Instant windowOpensAt,
            boolean openingHours,
            List<String> blockers,
            UUID contactId,
            Instant undoUntil,
            String followUp,
            FirstContactMode firstContactMode,
            String deadSite,
            boolean googleHoursMissing,
            String googleMapsUri) {
    }

    /** Adiado 3 vezes: saiu da seleção automática; só volta se eu fixar. */
    record Review(UUID clientId, String businessName, String category, String city, int postponeCount) {
    }

    /**
     * POST /api/queue/items/{id}/open: abrir waUrl, colar o PNG (jeito com imagem) ou anexar o vídeo
     * baixado de videoUrl (jeito com vídeo), "desfazer" até undoUntil; depois da mídia, copiar followUp
     * (a frase de benefícios; null sem template). Só texto: sem mídia e sem frase.
     */
    record Opened(
            UUID contactId,
            UUID itemId,
            String waUrl,
            String pngUrl,
            String videoUrl,
            String message,
            String locale,
            Instant sentAt,
            Instant undoUntil,
            String followUp,
            FirstContactMode firstContactMode) {
    }

    record SkipRequest(String reason) {
    }

    record MoveRequest(int position) {
    }
}
