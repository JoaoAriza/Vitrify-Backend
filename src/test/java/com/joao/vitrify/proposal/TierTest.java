package com.joao.vitrify.proposal;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.shared.i18n.SupportedLocales;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Os níveis: a sugestão por categoria e os textos para o cliente nos 8 idiomas. */
class TierTest {

    @ParameterizedTest
    @CsvSource({
            "Barbearia, 3", "Salão de beleza, 3", "Dentista, 3", "Academia, 3", "Pet shop, 3",
            "Padaria, 4", "Restaurante, 4", "Loja de roupas, 4",
            "Oficina mecânica, 2", "Eletricista, 2", "Contabilidade, 2",
            "Museu, 2"})
    void sugereOProximoNivelPelaCategoria(String category, int tier) {
        Tier.Suggestion suggestion = Tier.suggestedFor(category);

        assertThat(suggestion.tier().number()).isEqualTo(tier);
        assertThat(suggestion.reason()).isNotBlank();
    }

    @Test
    void categoriaVaziaNaoQuebra() {
        assertThat(Tier.suggestedFor(null).tier()).isEqualTo(Tier.ORCAMENTOS);
    }

    @Test
    void todoNivelTemNomeEItensProprios() {
        for (String locale : SupportedLocales.ALL) {
            ProposalLabels labels = ProposalLabels.forLocale(locale);
            Set<String> names = new HashSet<>();
            for (Tier tier : Tier.values()) {
                names.add(labels.name(tier));
                assertThat(labels.items(tier)).as("%s nível %d", locale, tier.number())
                        .hasSizeGreaterThanOrEqualTo(3)
                        .allSatisfy(item -> assertThat(item).isNotBlank().doesNotContain("|", "{"));
            }
            assertThat(names).as(locale).hasSize(5);
            assertThat(labels.setup("X$ 1")).as(locale).endsWith("X$ 1").doesNotContain("{0}");
            assertThat(labels.monthly("X$ 2")).as(locale).endsWith("X$ 2").doesNotContain("{0}");
        }
    }

    /** Idioma sem arquivo cairia no inglês sem ninguém perceber. */
    @Test
    void cadaIdiomaTemOSeuArquivo() {
        String english = ProposalLabels.forLocale("en").name(Tier.AGENDA);

        for (String locale : SupportedLocales.ALL) {
            if (!"en".equals(locale)) {
                assertThat(ProposalLabels.forLocale(locale).name(Tier.AGENDA)).as(locale).isNotEqualTo(english);
            }
        }
        assertThat(ProposalLabels.forLocale("pt-BR").name(Tier.AGENDA)).isEqualTo("Site com Agenda e Painel");
        assertThat(ProposalLabels.forLocale("pt-PT").name(Tier.AGENDA)).isEqualTo("Site com Marcações e Painel");
    }

    /** Regra do projeto: nada de WhatsApp automático, nem prometido para o cliente. */
    @Test
    void oAvisoDePedidoEPorEmail() {
        for (String locale : SupportedLocales.ALL) {
            assertThat(ProposalLabels.forLocale(locale).items(Tier.ORCAMENTOS)).as(locale)
                    .anySatisfy(item -> assertThat(item.toLowerCase()).containsAnyOf("e-mail", "email", "correo"))
                    .noneSatisfy(item -> assertThat(item).contains("WhatsApp"));
        }
    }
}
