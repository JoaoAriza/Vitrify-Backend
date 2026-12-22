package com.joao.vitrify.outreach.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** HANDOFF §8: "substituição de variáveis do template". */
class MessageRendererTest {

    private static final Map<String, String> VALUES = Map.of(
            "estabelecimento", "Padaria da Vila", "cidade", "Maringá", "meuNome", "João", "minhaEmpresa", "Vitrify");

    @Test
    void trocaCadaVariavelPeloValor() {
        String text = MessageRenderer.render("Olá, {{estabelecimento}} de {{cidade}}! Sou {{meuNome}}, da {{minhaEmpresa}}.",
                VALUES);

        assertThat(text).isEqualTo("Olá, Padaria da Vila de Maringá! Sou João, da Vitrify.");
    }

    @Test
    void aceitaEspacosDentroDasChavesERepeticao() {
        assertThat(MessageRenderer.render("{{ meuNome }} e {{meuNome}}", VALUES)).isEqualTo("João e João");
    }

    @Test
    void linkVazioNaoDeixaEspacoDuplo() {
        String text = MessageRenderer.render("Veja a prévia {{link}} e me diga.", Map.of());

        assertThat(text).isEqualTo("Veja a prévia e me diga.");
    }

    @Test
    void preservaOEspacoAntesDaPontuacaoDoFrances() {
        assertThat(MessageRenderer.render("Bonjour ! Voulez-vous en voir plus ?", Map.of()))
                .isEqualTo("Bonjour ! Voulez-vous en voir plus ?");
    }

    @Test
    void valorComCifraoOuBarraNaoQuebraASubstituicao() {
        // Matcher.appendReplacement trataria "$1" e "\" como referência de grupo sem o quoteReplacement.
        assertThat(MessageRenderer.render("{{estabelecimento}}", Map.of("estabelecimento", "Bar $1 \\ do Zé")))
                .isEqualTo("Bar $1 \\ do Zé");
    }

    @Test
    void apontaVariaveisDesconhecidas() {
        assertThat(MessageRenderer.unknownVariables("Oi {{nome}}, {{estabelecimento}} {{telefone}} {{nome}}",
                TemplatePurpose.AMOSTRA))
                .containsExactly("nome", "telefone");
        assertThat(MessageRenderer.unknownVariables("Sem variáveis", null)).isEmpty();
    }

    @Test
    void oSiteAntigoSoExisteNaMensagemDeSiteForaDoAr() {
        String body = "Il link porta a {{siteAntigo}}, che non si apre più.";

        assertThat(MessageRenderer.unknownVariables(body, TemplatePurpose.SITE_FORA_DO_AR)).isEmpty();
        assertThat(MessageRenderer.unknownVariables(body, TemplatePurpose.AMOSTRA)).containsExactly("siteAntigo");
        assertThat(MessageRenderer.unknownVariables(body, null)).containsExactly("siteAntigo");
        assertThat(MessageRenderer.render(body, Map.of("siteAntigo", "sartoria.it")))
                .isEqualTo("Il link porta a sartoria.it, che non si apre più.");
    }

    @Test
    void variaveisDaPropostaSoExistemNaProposta() {
        String body = "{{pacote}} {{itens}} {{valores}} {{estabelecimento}}";

        assertThat(MessageRenderer.unknownVariables(body, TemplatePurpose.PROPOSTA)).isEmpty();
        assertThat(MessageRenderer.unknownVariables(body, TemplatePurpose.VIDEO))
                .containsExactly("pacote", "itens", "valores");
        assertThat(MessageRenderer.unknownVariables("{{link}}", TemplatePurpose.PROPOSTA)).containsExactly("link");
    }
}
