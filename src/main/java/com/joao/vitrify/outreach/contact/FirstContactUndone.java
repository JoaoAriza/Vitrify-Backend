package com.joao.vitrify.outreach.contact;

import java.util.UUID;

/**
 * Um primeiro contato foi desfeito (dentro dos 10 s). Publicado na mesma transação do
 * "desfazer": a Fila do dia devolve o item e a vaga sem que este pacote dependa dela.
 */
public record FirstContactUndone(UUID attemptId, UUID clientId, UUID queueItemId) {
}
