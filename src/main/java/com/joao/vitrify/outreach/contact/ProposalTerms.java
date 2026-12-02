package com.joao.vitrify.outreach.contact;

import java.math.BigDecimal;

/**
 * O que foi proposto em um envio PROPOSTA.
 *
 * @param tier    nível de 1 a 5
 * @param setup   criação, pagamento único (nulo = não cobra)
 * @param monthly mensalidade (nulo = não cobra)
 */
public record ProposalTerms(int tier, BigDecimal setup, BigDecimal monthly, String currency) {
}
