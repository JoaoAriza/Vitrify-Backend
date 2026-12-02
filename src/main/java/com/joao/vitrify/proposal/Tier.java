package com.joao.vitrify.proposal;

import com.joao.vitrify.client.Amenity.Family;
import java.util.Arrays;
import java.util.Optional;

/**
 * Os 5 níveis de site que o dono vende, do site vitrine (a amostra do primeiro contato) ao
 * sistema sob medida. Aqui fica só o que é para o dono; o nome e o que cada nível inclui, no
 * idioma do cliente, estão em proposal/i18n ({@link ProposalLabels}) e o preço na
 * {@link PriceTable}.
 *
 * <p>O Vitrify vende os níveis, não os constrói: ele gera o nível 1 (a vitrine); os outros são
 * feitos fora daqui.
 */
public enum Tier {

    VITRINE(1, "É o que a amostra já mostra: comece por ele.", "R$ 0 a R$ 15/mês"),
    ORCAMENTOS(2, "Quando o cliente diz que quer guardar os contatos e os pedidos de orçamento.",
            "R$ 15 a R$ 40/mês"),
    AGENDA(3, "Quando o cliente quer que marquem horário pelo site ou quer editar tudo sozinho.",
            "R$ 40 a R$ 90/mês"),
    PEDIDOS(4, "Quando o cliente quer vender direto pelo site e controlar pedidos e estoque.",
            "R$ 80 a R$ 180/mês"),
    SOB_MEDIDA(5, "Quando o cliente pede um sistema interno para operar a empresa. Combine o escopo antes "
            + "de mandar preço.", "R$ 180 a R$ 450+/mês");

    /** @param reason por que este nível combina com o tipo de negócio */
    public record Suggestion(Tier tier, String reason) {
    }

    private final int number;
    private final String trigger;
    private final String infraCost;

    Tier(int number, String trigger, String infraCost) {
        this.number = number;
        this.trigger = trigger;
        this.infraCost = infraCost;
    }

    public int number() {
        return number;
    }

    /** Quando oferecer (o "gatilho comercial" da planilha). */
    public String trigger() {
        return trigger;
    }

    /** Custo mensal estimado do dono com a infraestrutura: a mensalidade tem que cobrir. */
    public String infraCost() {
        return infraCost;
    }

    public static Optional<Tier> of(int number) {
        return Arrays.stream(values()).filter(t -> t.number == number).findFirst();
    }

    /** O próximo passo natural depois da vitrine, pelo tipo de negócio da categoria. */
    public static Suggestion suggestedFor(String category) {
        return switch (Family.of(category)) {
            case BEAUTY, HEALTH, FITNESS, PET -> new Suggestion(AGENDA, "negócio que trabalha com hora marcada");
            case FOOD, RETAIL -> new Suggestion(PEDIDOS, "negócio que vende produtos");
            case AUTO, HOME_SERVICES, OFFICE -> new Suggestion(ORCAMENTOS, "negócio que fecha por orçamento");
            case OTHER -> new Suggestion(ORCAMENTOS, "o passo mais simples depois da vitrine");
        };
    }
}
