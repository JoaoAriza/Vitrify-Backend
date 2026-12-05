package com.joao.vitrify.client;

/**
 * Funil (HANDOFF §4.6): NOVO → VITRINE_GERADA → NA_FILA → ENVIADO → RESPONDEU →
 * AMOSTRA_ACEITA → VIDEO_ENVIADO → FECHADO, com saídas laterais RECUSOU / SEM_RESPOSTA /
 * SEM_WHATSAPP (o número não tem WhatsApp: a mensagem não saiu). Calculado pelo sistema — o
 * cadastro nunca recebe status de fora.
 */
public enum ClientStatus {
    NOVO,
    VITRINE_GERADA,
    NA_FILA,
    ENVIADO,
    RESPONDEU,
    AMOSTRA_ACEITA,
    VIDEO_ENVIADO,
    FECHADO,
    RECUSOU,
    SEM_RESPOSTA,
    SEM_WHATSAPP
}
