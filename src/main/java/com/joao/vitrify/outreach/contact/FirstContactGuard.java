package com.joao.vitrify.outreach.contact;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.outreach.dnc.DoNotContactService;
import com.joao.vitrify.settings.AppSettings;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * A trava do primeiro contato (HANDOFF §4.9), no backend e não só na tela:
 * <ol>
 *   <li>fora da lista "não contatar" (telefone e place_id);</li>
 *   <li>telefone com WhatsApp;</li>
 *   <li>nunca recebeu primeiro contato — nem o mesmo telefone ou place_id em outro cadastro;</li>
 *   <li>limite diário de primeiros contatos (padrão 20, teto 50 no código), no fuso do dono;</li>
 *   <li>intervalo mínimo entre primeiros contatos (padrão 3 min).</li>
 * </ol>
 * Quem chama precisa segurar o lock das configurações (SettingsService.lockForFirstContact)
 * na mesma transação: senão duas chamadas simultâneas passariam juntas pela última vaga.
 *
 * <p>A Fila do dia (fase 4b) usa esta mesma checagem e acrescenta as janelas de horário.
 */
@Component
public class FirstContactGuard {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    /** Resultado da checagem: vazio = pode enviar. */
    public record Result(List<String> blockers, long sentToday, int dailyCap, Instant nextAllowedAt) {

        public boolean allowed() {
            return blockers.isEmpty();
        }
    }

    private final ContactAttemptRepository attempts;
    private final DoNotContactService doNotContact;

    FirstContactGuard(ContactAttemptRepository attempts, DoNotContactService doNotContact) {
        this.attempts = attempts;
        this.doNotContact = doNotContact;
    }

    public Result check(Client client, AppSettings settings, Instant now) {
        List<String> blockers = new ArrayList<>();
        ZoneId zone = settings.ownerZone();

        if (doNotContact.isBlocked(client.getPhoneE164(), client.getPlaceId())) {
            blockers.add("Este cliente está na lista \"não contatar\".");
        }
        if (!client.isWhatsappEnabled()) {
            blockers.add("O telefone está marcado sem WhatsApp (provável fixo). Se o número tem WhatsApp, "
                    + "ajuste no cadastro.");
        }
        previousFirstContact(client).ifPresent(previous -> blockers.add(
                "Este número já recebeu o primeiro contato em " + DAY.format(previous.getSentAt().atZone(zone))
                        + (previous.getClientId().equals(client.getId()) ? "." : " (em outro cadastro).")));

        // "Hoje" é o dia no fuso do dono (HANDOFF §4.9), não o dia em UTC.
        Instant startOfDay = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant();
        long sentToday = attempts.countByKindAndUndoneFalseAndSentAtGreaterThanEqual(ContactKind.AMOSTRA, startOfDay);
        int cap = settings.effectiveDailyCap();
        if (sentToday >= cap) {
            blockers.add("Limite de " + cap + " primeiros contatos por dia atingido (" + sentToday
                    + " hoje). Libera amanhã.");
        }

        Instant nextAllowedAt = null;
        Optional<ContactAttempt> last = attempts.findFirstByKindAndUndoneFalseOrderBySentAtDesc(ContactKind.AMOSTRA);
        if (last.isPresent() && settings.getMinSendIntervalS() > 0) {
            Instant next = last.get().getSentAt().plus(Duration.ofSeconds(settings.getMinSendIntervalS()));
            if (next.isAfter(now)) {
                nextAllowedAt = next;
                blockers.add("Intervalo mínimo de " + Math.round(settings.getMinSendIntervalS() / 60.0)
                        + " min entre primeiros contatos: o próximo libera às " + TIME.format(next.atZone(zone)) + ".");
            }
        }
        return new Result(List.copyOf(blockers), sentToday, cap, nextAllowedAt);
    }

    /** O primeiro contato mais antigo deste cliente, do mesmo telefone ou do mesmo place_id. */
    Optional<ContactAttempt> previousFirstContact(Client client) {
        Optional<ContactAttempt> byClientOrPhone = attempts
                .findFirstContactsByClientOrPhone(client.getId(), client.getPhoneE164()).stream().findFirst();
        if (byClientOrPhone.isPresent() || client.getPlaceId() == null) {
            return byClientOrPhone;
        }
        return attempts.findFirstContactsByPlaceId(client.getPlaceId()).stream().findFirst();
    }
}
