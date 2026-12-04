package com.joao.vitrify.outreach.template;

/**
 * AMOSTRA = primeiro contato com a imagem (vai com o PNG); CONVITE = primeiro contato só com texto,
 * que pede para mandar o vídeo (em Configurações escolhe-se qual dos dois sai).
 * VIDEO = texto curto do envio do vídeo.
 * BENEFICIOS_* = a frase com os motivos para ter o site, que vai depois da mídia: curta depois
 * da imagem do primeiro contato, completa depois do vídeo. Opcionais: sem template, só não há
 * frase para copiar (nada é bloqueado).
 * PROPOSTA = nível, o que inclui e preço; tem variáveis só dela ({{pacote}}, {{itens}}, {{valores}}).
 */
public enum TemplatePurpose {
    AMOSTRA,
    CONVITE,
    VIDEO,
    BENEFICIOS_AMOSTRA,
    BENEFICIOS_VIDEO,
    PROPOSTA
}
