package com.joao.vitrify.outcome;

import com.joao.vitrify.client.ClientStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.time.Instant;

/**
 * O clique que registrou uma resposta ou um resultado, para poder desfazer. Não é a data da
 * resposta: essa pode ser de dias atrás. O que o sistema registra sozinho não tem.
 *
 * @param at     quando foi registrado
 * @param before a situação do cliente antes
 * @param after  a situação que o registro deixou: se já é outra, desfazer apagaria o que veio depois
 */
@Embeddable
public record Registration(
        @Column(name = "registered_at", updatable = false) Instant at,
        @Enumerated(EnumType.STRING) @Column(name = "status_before", updatable = false) ClientStatus before,
        @Enumerated(EnumType.STRING) @Column(name = "status_after", updatable = false) ClientStatus after) {
}
