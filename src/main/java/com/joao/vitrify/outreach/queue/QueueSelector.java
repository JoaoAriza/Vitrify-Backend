package com.joao.vitrify.outreach.queue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Quem é escolhido (HANDOFF §4.9), sem banco nem relógio:
 * <ol>
 *   <li>adiados de dias anteriores (quem foi mais adiado primeiro);</li>
 *   <li>score do lead, maior primeiro;</li>
 *   <li>mais antigo no pool primeiro (cadastro não envelhece esquecido);</li>
 *   <li>diversificação: no máximo N% do limite do dia para a mesma categoria na mesma cidade.</li>
 * </ol>
 */
final class QueueSelector {

    /** Adiado 3 vezes sai da seleção automática e vai para "revisar". */
    static final int MAX_AUTOMATIC_POSTPONES = 2;

    record Candidate(UUID clientId, String category, String city, Instant createdAt, int score,
                     int postponeCount) {

        boolean postponed() {
            return postponeCount > 0;
        }

        String group() {
            return groupOf(category, city);
        }
    }

    record Pick(Candidate candidate, QueueItem.Reason reason) {
    }

    static final Comparator<Candidate> PRIORITY = Comparator
            .comparing((Candidate c) -> !c.postponed())
            .thenComparing(Candidate::postponeCount, Comparator.reverseOrder())
            .thenComparing(Candidate::score, Comparator.reverseOrder())
            .thenComparing(Candidate::createdAt)
            .thenComparing(Candidate::clientId);

    private QueueSelector() {
    }

    /** Quantos da mesma categoria + cidade cabem num dia com este limite (pelo menos 1). */
    static int maxPerGroup(int dailyCap, int diversityMaxPct) {
        return Math.max(1, dailyCap * diversityMaxPct / 100);
    }

    /**
     * @param alreadyInGroup quantos de cada grupo já estão na fila hoje (enviados ou pendentes)
     */
    static List<Pick> select(List<Candidate> candidates, int slots, int maxPerGroup,
                             Map<String, Integer> alreadyInGroup) {
        List<Pick> picks = new ArrayList<>();
        if (slots <= 0) {
            return picks;
        }
        Map<String, Integer> used = new HashMap<>(alreadyInGroup);
        List<Candidate> ordered = candidates.stream().sorted(PRIORITY).toList();
        for (Candidate candidate : ordered) {
            if (picks.size() >= slots) {
                break;
            }
            int inGroup = used.getOrDefault(candidate.group(), 0);
            if (inGroup >= maxPerGroup) {
                continue;
            }
            used.put(candidate.group(), inGroup + 1);
            picks.add(new Pick(candidate,
                    candidate.postponed() ? QueueItem.Reason.ADIADO : QueueItem.Reason.SCORE));
        }
        return picks;
    }

    static String groupOf(String category, String city) {
        return normalize(category) + "|" + normalize(city);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
