package com.joao.vitrify.client;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Serviço ou produto da vitrine. Preço em texto livre ("R$ 35", "a partir de 50",
 * "sob consulta") — é o que o dono do negócio escreveria no próprio site.
 */
public record ServiceItem(
        @NotBlank(message = "Informe o nome.") @Size(max = 120) String name,
        @Size(max = 500) String description,
        @Size(max = 40) String price) {
}
