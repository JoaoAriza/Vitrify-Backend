package com.joao.vitrify.outreach.contact;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.outreach.dnc.DoNotContactService;
import com.joao.vitrify.settings.AppSettings;
import com.joao.vitrify.shared.i18n.CountryCatalog;
import com.joao.vitrify.shared.i18n.CountryInfo;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * A trava do primeiro contato (HANDOFF §4.9), no backend e não só na tela:
 * <ol>
 *   <li>fora da lista "não contatar" (telefone e place_id);</li>
 *   <li>telefone com WhatsApp;</li>
 *   <li>nunca recebeu primeiro contato — nem o mesmo telefone ou place_id em outro cadastro;</li>
 *   <li>limite diário de primeiros contatos (padrão 20, teto 50 no código; metade com o freio
 *       de qualidade ligado), no fuso do dono; número que ficou "WhatsApp não disponível" devolve
 *       a vaga;</li>
 *   <li>intervalo mínimo entre primeiros contatos (padrão 3 min);</li>
 *   <li>janela do cliente (no fuso dele) aberta agora e dentro da minha disponibilidade: o horário
 *       de funcionamento do cadastro; sem ele, a janela padrão das Configurações.</li>
 * </ol>
 * Quem registra o envio precisa segurar o lock da fila do dia (QueueService.open) na mesma
 * transação: senão duas chamadas simultâneas passariam juntas pela última vaga.
 */
@Component
public class FirstContactGuard {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter WEEKDAY_HOUR =
            DateTimeFormatter.ofPattern("EEE HH:mm", Locale.of("pt", "BR"));
    /** Até onde procurar a próxima janela (uma semana cobre fim de semana e feriado longo). */
    public static final Duration WINDOW_HORIZON = Duration.ofDays(8);

    /**
     * Resultado da checagem: blockers vazio = pode enviar.
     *
     * @param nextAllowedAt  quando o intervalo mínimo libera (null = já liberou)
     * @param windowOpensAt  próxima abertura da janela (null = aberta agora ou nenhuma à vista)
     * @param windowClosesAt quando a janela aberta agora fecha (null = fechada)
     */
    public record Result(List<String> blockers, long sentToday, int dailyCap, Instant nextAllowedAt,
                         Instant windowOpensAt, Instant windowClosesAt, QualityBrake.Status brake) {

        public boolean allowed() {
            return blockers.isEmpty();
        }
    }

    /** Só o limite do dia, para a tela da fila. */
    public record DailyCount(long sentToday, int dailyCap, Instant nextAllowedAt, QualityBrake.Status brake) {
    }

    private final ContactAttemptRepository attempts;
    private final DoNotContactService doNotContact;
    private final QualityBrake brake;
    private final CountryCatalog countries;

    FirstContactGuard(ContactAttemptRepository attempts, DoNotContactService doNotContact, QualityBrake brake,
                      CountryCatalog countries) {
        this.attempts = attempts;
        this.doNotContact = doNotContact;
        this.brake = brake;
        this.countries = countries;
    }

    public Result check(Client client, AppSettings settings, Instant now) {
        List<String> blockers = new ArrayList<>(clientBlockers(client, settings));
        ZoneId ownerZone = settings.ownerZone();

        DailyCount count = dailyCount(settings, now);
        if (count.sentToday() >= count.dailyCap()) {
            blockers.add("Limite de " + count.dailyCap() + " primeiros contatos por dia atingido ("
                    + count.sentToday() + " hoje). Libera amanhã.");
        }
        if (count.nextAllowedAt() != null) {
            blockers.add("Intervalo mínimo de " + Math.round(settings.getMinSendIntervalS() / 60.0)
                    + " min entre primeiros contatos: o próximo libera às "
                    + TIME.format(count.nextAllowedAt().atZone(ownerZone)) + ".");
        }

        ZoneId clientZone = zoneOf(client, settings);
        SendWindows windows = windowsOf(client, settings);
        Optional<SendWindows.Interval> open = windows.openAt(now);
        Instant opensAt = null;
        if (open.isEmpty()) {
            Optional<SendWindows.Interval> next = windows.next(now, WINDOW_HORIZON);
            if (next.isPresent()) {
                opensAt = next.get().start();
                blockers.add(windowClosedMessage(opensAt, now, ownerZone, clientZone));
            } else if (windows.fromOpeningHours()) {
                blockers.add("O horário de funcionamento do cliente não cruza com a sua disponibilidade na próxima "
                        + "semana — confira o horário no cadastro ou a sua disponibilidade em Configurações.");
            } else {
                blockers.add("A janela do cliente não cruza com o seu horário de envio na próxima semana — "
                        + "ajuste as janelas em Configurações.");
            }
        }
        return new Result(List.copyOf(blockers), count.sentToday(), count.dailyCap(), count.nextAllowedAt(),
                opensAt, open.map(SendWindows.Interval::end).orElse(null), count.brake());
    }

    /** O que impede este cliente de receber o primeiro contato, independente do dia e da hora. */
    public List<String> clientBlockers(Client client, AppSettings settings) {
        List<String> blockers = new ArrayList<>();
        if (doNotContact.isBlocked(client.getPhoneE164(), client.getPlaceId())) {
            blockers.add("Este cliente está na lista \"não contatar\".");
        }
        if (!client.isWhatsappEnabled()) {
            blockers.add("O telefone está marcado sem WhatsApp (provável fixo). Se o número tem WhatsApp, "
                    + "ajuste no cadastro.");
        }
        previousFirstContact(client).ifPresent(previous -> blockers.add(
                "Este número já recebeu o primeiro contato em "
                        + DAY.format(previous.getSentAt().atZone(settings.ownerZone()))
                        + (previous.getClientId().equals(client.getId()) ? "." : " (em outro cadastro).")));
        return blockers;
    }

    /** Envios de hoje × limite (com o freio) e quando o intervalo mínimo libera o próximo. */
    public DailyCount dailyCount(AppSettings settings, Instant now) {
        ZoneId zone = settings.ownerZone();
        // "Hoje" é o dia no fuso do dono (HANDOFF §4.9), não o dia em UTC.
        Instant startOfDay = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant();
        // Número sem WhatsApp não ocupa vaga: a mensagem não saiu (decisão do dono, 05/12).
        long sentToday = attempts.countFirstContactsTakingSlot(startOfDay);
        QualityBrake.Status brakeStatus = brake.status(settings, now);
        int cap = brakeStatus.apply(settings.effectiveDailyCap());

        Instant nextAllowedAt = null;
        if (settings.getMinSendIntervalS() > 0) {
            Optional<ContactAttempt> last = attempts.findFirstByKindAndUndoneFalseOrderBySentAtDesc(ContactKind.AMOSTRA);
            if (last.isPresent()) {
                Instant next = last.get().getSentAt().plus(Duration.ofSeconds(settings.getMinSendIntervalS()));
                nextAllowedAt = next.isAfter(now) ? next : null;
            }
        }
        return new DailyCount(sentToday, cap, nextAllowedAt, brakeStatus);
    }

    /**
     * Quando dá para mandar para este cliente: o horário de funcionamento dele (sem horário no
     * cadastro, a janela padrão) cruzado com a minha disponibilidade.
     */
    public SendWindows windowsOf(Client client, AppSettings settings) {
        return SendWindows.of(settings, zoneOf(client, settings), client.getOpeningHours());
    }

    /**
     * Fuso do cliente: o do cadastro; sem ele, o padrão do país; sem país conhecido, o meu
     * (melhor errar para o meu horário do que mandar de madrugada para ninguém).
     */
    public ZoneId zoneOf(Client client, AppSettings settings) {
        if (client.getTimeZone() != null) {
            try {
                return ZoneId.of(client.getTimeZone());
            } catch (DateTimeException e) {
                // cadastro antigo com fuso inválido: cai para o padrão do país
            }
        }
        return countries.find(client.getCountryCode())
                .map(CountryInfo::defaultTimeZone)
                .filter(zone -> zone != null && !zone.isBlank())
                .map(ZoneId::of)
                .orElseGet(settings::ownerZone);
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

    private static String windowClosedMessage(Instant opensAt, Instant now, ZoneId ownerZone, ZoneId clientZone) {
        LocalDate today = now.atZone(ownerZone).toLocalDate();
        boolean sameDay = opensAt.atZone(ownerZone).toLocalDate().equals(today);
        String mine = (sameDay ? "às " + HOUR.format(opensAt.atZone(ownerZone))
                : WEEKDAY_HOUR.format(opensAt.atZone(ownerZone)));
        String theirs = clientZone.getRules().getOffset(opensAt).equals(ownerZone.getRules().getOffset(opensAt))
                ? ""
                : " (" + HOUR.format(opensAt.atZone(clientZone)) + " no horário do cliente)";
        return "Fora da janela de envio agora: a próxima abre " + mine + theirs + ".";
    }
}
