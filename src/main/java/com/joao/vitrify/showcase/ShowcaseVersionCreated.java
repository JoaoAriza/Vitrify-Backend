package com.joao.vitrify.showcase;

import java.util.UUID;

/**
 * Publicado dentro da transação que cria uma versão; a fila de vídeo escuta depois do commit
 * (@TransactionalEventListener AFTER_COMMIT), então nunca processa uma versão desfeita.
 *
 * @param videoShowcaseId a vitrine do modelo preferido, a única com vídeo
 */
public record ShowcaseVersionCreated(UUID clientId, int version, UUID videoShowcaseId) {
}
