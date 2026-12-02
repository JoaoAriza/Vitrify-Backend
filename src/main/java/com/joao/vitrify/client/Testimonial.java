package com.joao.vitrify.client;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Depoimento digitado no cadastro ("O que dizem os clientes"): o que um cliente disse ao
 * negócio, quem disse e a nota. Nunca o texto de uma avaliação do Google (HANDOFF-ESTADO §8:
 * termos, LGPD e seleção enganosa).
 */
public record Testimonial(
        @NotBlank(message = "Escreva o depoimento.")
        @Size(max = 400, message = "No máximo 400 caracteres.") String text,
        @NotBlank(message = "Informe quem escreveu.")
        @Size(max = 60, message = "No máximo 60 caracteres.") String author,
        @NotNull(message = "Dê uma nota de 1 a 5.")
        @Min(value = 1, message = "Dê uma nota de 1 a 5.")
        @Max(value = 5, message = "Dê uma nota de 1 a 5.") Integer rating) {
}
