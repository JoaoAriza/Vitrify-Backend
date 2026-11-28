package com.joao.vitrify.showcase;

/**
 * Vídeo de rolagem da vitrine (HANDOFF §4.4.1, fase 3b). Só a vitrine do modelo preferido
 * tem vídeo; nas outras o status fica nulo. Toda versão nova nasce PENDENTE.
 */
public enum VideoStatus {
    PENDENTE,
    GERANDO,
    PRONTO,
    ERRO
}
