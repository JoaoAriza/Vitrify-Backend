package com.joao.vitrify.client;

import java.math.BigDecimal;

/**
 * O que vem do Google e não é editável no cadastro: a nota, quantas avaliações e o link do
 * lugar no Maps (para "ver as avaliações no Google"). Nulos quando o Google não informa.
 */
public record GoogleFacts(BigDecimal rating, Integer ratingCount, String mapsUri) {

    public static final GoogleFacts NONE = new GoogleFacts(null, null, null);

    /** Nota boa o bastante para a vitrine mostrar sem ninguém pedir (dá para mudar no cadastro). */
    public boolean worthShowing() {
        return rating != null && rating.compareTo(new BigDecimal("4.0")) >= 0;
    }
}
