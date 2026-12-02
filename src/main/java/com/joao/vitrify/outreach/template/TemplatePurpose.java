package com.joao.vitrify.outreach.template;

/**
 * AMOSTRA = primeiro contato (vai com o PNG); VIDEO = texto curto do envio do vídeo.
 * BENEFICIOS_* = a frase com os motivos para ter o site, que vai depois da mídia: curta depois
 * da imagem do primeiro contato, completa depois do vídeo. Opcionais: sem template, só não há
 * frase para copiar (nada é bloqueado).
 * PROPOSTA = nível, o que inclui e preço; tem variáveis só dela ({{pacote}}, {{itens}}, {{valores}}).
 */
public enum TemplatePurpose {
    AMOSTRA,
    VIDEO,
    BENEFICIOS_AMOSTRA,
    BENEFICIOS_VIDEO,
    PROPOSTA
}
