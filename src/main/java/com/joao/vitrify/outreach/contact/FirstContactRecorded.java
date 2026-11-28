package com.joao.vitrify.outreach.contact;

import java.util.UUID;

/**
 * Um primeiro contato foi registrado. Publicado na mesma transação: a busca marca o negócio
 * como "contatado" em known_place sem que este pacote dependa dela.
 */
public record FirstContactRecorded(UUID attemptId, UUID clientId) {
}
