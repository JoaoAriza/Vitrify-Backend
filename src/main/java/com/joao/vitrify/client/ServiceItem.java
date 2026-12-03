package com.joao.vitrify.client;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Serviço ou produto da vitrine. Preço em texto livre ("R$ 35", "a partir de 50",
 * "sob consulta") — é o que o dono do negócio escreveria no próprio site. Mais de um preço
 * vai separado por "|": "Carro pequeno €120 | SUV €150".
 *
 * @param includes a composição, um item por linha: o que a lavagem faz, o que vem no
 *                 hambúrguer; nunca nulo (cadastros e versões antigos não têm o campo)
 */
public record ServiceItem(
        @NotBlank(message = "Informe o nome.") @Size(max = 120) String name,
        @Size(max = 500) String description,
        @Size(max = 80, message = "No máximo 80 caracteres.") String price,
        @Size(max = 30, message = "No máximo 30 linhas.")
        List<@Size(max = 120, message = "No máximo 120 caracteres por linha.") String> includes) {

    public ServiceItem {
        includes = includes == null ? List.of() : includes;
    }

    public ServiceItem(String name, String description, String price) {
        this(name, description, price, List.of());
    }
}
