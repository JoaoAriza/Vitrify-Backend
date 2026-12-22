package com.joao.vitrify.outreach.contact;

import com.joao.vitrify.settings.AppSettings;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Freio automático por qualidade (HANDOFF §4.9): se nos últimos 7 dias eu marcar 2+
 * "bloqueou/denunciou", o limite diário cai pela metade por 7 dias. Recusa educada
 * ({@link #NOT_INTERESTED}) não conta, a não ser que eu ponha um percentual nas Configurações.
 *
 * <p>Sem estado guardado: o freio está ativo hoje se disparou em algum dos últimos 7 dias,
 * olhando para trás a partir dos resultados registrados. De cada cliente vale só o último:
 * corrigir um resultado grava outra linha, e é a correção que conta (e desfaz o freio sozinha).
 */
@Component
public class QualityBrake {

    /** Com isso no percentual, as recusas ficam fora do freio (o padrão, V34). */
    private static final int REFUSALS_OFF = 0;
    /** Abaixo disso o percentual não diz nada (1 recusa em 1 resposta = 100%). */
    public static final int MIN_RESPONSES_FOR_PERCENT = 5;
    static final int WINDOW_DAYS = 7;
    /**
     * As recusas educadas: respondeu que não quer. "Recebe muitas ofertas" e "faz com IA" eram registrados
     * como "sem interesse", então contam (ou não contam) junto com ele.
     */
    static final Set<String> NOT_INTERESTED = Set.of("SEM_INTERESSE", "RECEBE_MUITAS_OFERTAS", "FAZ_COM_IA");
    /** Até onde olhar disparos antigos (um disparo há 20 dias pode ter adiado o seguinte). */
    static final int HORIZON_DAYS = 3 * WINDOW_DAYS;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");

    public record Status(boolean active, String reason) {

        static final Status OFF = new Status(false, null);

        /** Metade do limite, nunca menos de 1. */
        public int apply(int cap) {
            return active ? Math.max(1, cap / 2) : cap;
        }
    }

    private record Outcome(String result, String refusalReason, Instant decidedAt) {
    }

    private final JdbcClient jdbc;

    QualityBrake(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Status status(AppSettings settings, Instant now) {
        ZoneId zone = settings.ownerZone();
        LocalDate today = now.atZone(zone).toLocalDate();
        LocalDate first = today.minusDays(HORIZON_DAYS);
        Instant from = first.minusDays(WINDOW_DAYS - 1).atStartOfDay(zone).toInstant();
        // SEM_RESPOSTA é automático e não diz nada sobre a mensagem: fica fora da conta.
        List<Outcome> outcomes = jdbc.sql("""
                        select distinct on (client_id) result, refusal_reason, decided_at from outcome
                        where decided_at >= :from and decided_at <= :now and result <> 'SEM_RESPOSTA'
                        order by client_id, decided_at desc""")
                .param("from", java.sql.Timestamp.from(from))
                .param("now", java.sql.Timestamp.from(now))
                .query((rs, n) -> new Outcome(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant()))
                .list();
        if (outcomes.isEmpty()) {
            return Status.OFF;
        }
        // Dia a dia, do mais antigo para hoje: o freio dispara quando a condição vale e ele não
        // está ligado; ligado, vale 7 dias (o dia do disparo + 6) e só depois pode disparar de
        // novo — os mesmos resultados não esticam o freio para além dos 7 dias.
        LocalDate lastTrigger = null;
        String lastReason = null;
        for (LocalDate day = first; !day.isAfter(today); day = day.plusDays(1)) {
            boolean active = lastTrigger != null && !day.isAfter(lastTrigger.plusDays(WINDOW_DAYS - 1));
            if (!active) {
                String reason = triggered(outcomes, day, zone, settings, now);
                if (reason != null) {
                    lastTrigger = day;
                    lastReason = reason;
                }
            }
        }
        if (lastTrigger == null || today.isAfter(lastTrigger.plusDays(WINDOW_DAYS - 1))) {
            return Status.OFF;
        }
        return new Status(true, lastReason + " O limite diário caiu pela metade até "
                + DAY.format(lastTrigger.plusDays(WINDOW_DAYS - 1)) + " — revise a mensagem e a segmentação.");
    }

    /** O freio dispara no fim do dia "day" olhando os 7 dias até ele? Devolve o motivo. */
    private static String triggered(List<Outcome> outcomes, LocalDate day, ZoneId zone, AppSettings settings,
                                    Instant now) {
        Instant start = day.minusDays(WINDOW_DAYS - 1).atStartOfDay(zone).toInstant();
        Instant end = day.plusDays(1).atStartOfDay(zone).toInstant();
        int responses = 0;
        int notInterested = 0;
        int blocked = 0;
        for (Outcome o : outcomes) {
            if (o.decidedAt().isBefore(start) || !o.decidedAt().isBefore(end) || o.decidedAt().isAfter(now)) {
                continue;
            }
            // Sem WhatsApp a mensagem nem chegou: não é resposta (e corrige uma recusa registrada antes).
            if ("SEM_WHATSAPP".equals(o.result())) {
                continue;
            }
            responses++;
            if (o.refusalReason() != null && NOT_INTERESTED.contains(o.refusalReason())) {
                notInterested++;
            } else if ("BLOQUEOU_OU_DENUNCIOU".equals(o.refusalReason())) {
                blocked++;
            }
        }
        if (blocked >= settings.getBrakeBlockCount()) {
            return "Freio de qualidade: " + blocked + " bloqueios/denúncias em 7 dias.";
        }
        int limit = settings.getBrakeRefusalPct();
        if (limit != REFUSALS_OFF && responses >= MIN_RESPONSES_FOR_PERCENT
                && notInterested * 100 >= limit * responses) {
            return "Freio de qualidade: " + notInterested + " de " + responses
                    + " respostas em 7 dias foram \"sem interesse\", \"recebe muitas ofertas\" ou \"faz com IA\""
                    + " (limite " + limit + "%).";
        }
        return null;
    }
}
