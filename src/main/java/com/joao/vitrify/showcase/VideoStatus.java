package com.joao.vitrify.showcase;

/**
 * Vídeo de rolagem da vitrine (HANDOFF §4.4.1, fase 3b). Só tem vídeo a vitrine que o dono
 * escolheu ("Gerar vídeo"), uma por versão; nas outras, e em toda versão nova, o status é nulo.
 */
public enum VideoStatus {
    PENDENTE,
    GERANDO,
    PRONTO,
    ERRO
}
