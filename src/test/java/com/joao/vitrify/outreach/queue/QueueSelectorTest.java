package com.joao.vitrify.outreach.queue;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.outreach.queue.QueueSelector.Candidate;
import com.joao.vitrify.outreach.queue.QueueSelector.Pick;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Quem é escolhido (HANDOFF §4.9): adiado > score > antiguidade, com diversificação. */
class QueueSelectorTest {

    private static final Instant T0 = Instant.parse("2026-11-01T12:00:00Z");

    private static Candidate candidate(String name, String category, String city, int ageDays, int score,
                                       int postpones) {
        return new Candidate(UUID.nameUUIDFromBytes(name.getBytes()), category, city,
                T0.minusSeconds(ageDays * 86_400L), score, postpones);
    }

    private static List<UUID> ids(List<Pick> picks) {
        return picks.stream().map(p -> p.candidate().clientId()).toList();
    }

    @Test
    void adiadoPrimeiroDepoisScoreDepoisOMaisAntigo() {
        Candidate newHighScore = candidate("novo, score 90", "Padaria", "Maringá", 1, 90, 0);
        Candidate oldLowScore = candidate("antigo, score 10", "Barbearia", "Maringá", 30, 10, 0);
        Candidate olderLowScore = candidate("mais antigo, score 10", "Mercado", "Maringá", 60, 10, 0);
        Candidate postponed = candidate("adiado", "Farmácia", "Maringá", 2, 0, 1);
        Candidate postponedTwice = candidate("adiado 2x", "Pet shop", "Maringá", 2, 0, 2);

        List<Pick> picks = QueueSelector.select(
                List.of(newHighScore, oldLowScore, olderLowScore, postponed, postponedTwice), 10, 10, Map.of());

        assertThat(ids(picks)).containsExactly(postponedTwice.clientId(), postponed.clientId(),
                newHighScore.clientId(), olderLowScore.clientId(), oldLowScore.clientId());
        assertThat(picks.get(0).reason()).isEqualTo(QueueItem.Reason.ADIADO);
        assertThat(picks.get(2).reason()).isEqualTo(QueueItem.Reason.SCORE);
    }

    @Test
    void nuncaPassaDasVagas() {
        List<Candidate> many = java.util.stream.IntStream.range(0, 30)
                .mapToObj(i -> candidate("c" + i, "Categoria " + i, "Maringá", i, 0, 0)).toList();

        assertThat(QueueSelector.select(many, 20, 10, Map.of())).hasSize(20);
        assertThat(QueueSelector.select(many, 0, 10, Map.of())).isEmpty();
    }

    @Test
    void diversificacaoNoMaximoMetadeDoLimiteNaMesmaCategoriaECidade() {
        int maxPerGroup = QueueSelector.maxPerGroup(20, 50);
        List<Candidate> bakeries = java.util.stream.IntStream.range(0, 15)
                .mapToObj(i -> candidate("padaria " + i, "Padaria", "Maringá", 100 - i, 50, 0)).toList();
        Candidate otherCity = candidate("padaria em Londrina", "Padaria", "Londrina", 1, 0, 0);
        Candidate otherCategory = candidate("barbearia", " barbearia ", "MARINGÁ", 1, 0, 0);

        List<Pick> picks = QueueSelector.select(
                java.util.stream.Stream.concat(bakeries.stream(), java.util.stream.Stream.of(otherCity, otherCategory))
                        .toList(), 20, maxPerGroup, Map.of());

        assertThat(maxPerGroup).isEqualTo(10);
        assertThat(picks).hasSize(12);
        assertThat(picks.stream().filter(p -> p.candidate().group().equals("padaria|maringá"))).hasSize(10);
    }

    @Test
    void diversificacaoContaQuemJaEstaNaFila() {
        Candidate bakery = candidate("padaria", "Padaria", "Maringá", 1, 0, 0);

        assertThat(QueueSelector.select(List.of(bakery), 5, 2, Map.of("padaria|maringá", 2))).isEmpty();
        assertThat(QueueSelector.maxPerGroup(1, 50)).as("pelo menos 1").isEqualTo(1);
    }
}
