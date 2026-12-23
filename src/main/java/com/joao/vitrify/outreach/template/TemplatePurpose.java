package com.joao.vitrify.outreach.template;

/**
 * O primeiro contato tem um texto para cada jeito de sair (em Configurações escolhe-se qual):
 * AMOSTRA = com a imagem (vai com o PNG); CONVITE = só texto, que pede para mandar o vídeo;
 * AMOSTRA_VIDEO = com o vídeo já no primeiro contato.
 * SITE_FORA_DO_AR = o de quem tem no Google o link de um site que não existe mais: avisa disso e pergunta se
 * quer ver o exemplo. Sai sozinho para esses, só texto, qualquer que seja o jeito escolhido; tem uma
 * variável só dele ({{siteAntigo}}).
 * SEM_HORARIO = o de quem tem a ficha do Google sem horário: avisa disso e pergunta se quer ver o exemplo. Sai
 * como o de cima (sozinho e só texto), com as variáveis comuns.
 * VIDEO = texto curto do envio do vídeo, depois do aceite.
 * BENEFICIOS_* = a frase com os motivos para ter o site, que vai depois da mídia: curta depois
 * da imagem ou do vídeo do primeiro contato (BENEFICIOS_AMOSTRA), completa depois do vídeo do
 * aceite (BENEFICIOS_VIDEO). Opcionais: sem template, só não há frase para copiar (nada é bloqueado).
 * PROPOSTA = nível, o que inclui e preço; tem variáveis só dela ({{pacote}}, {{itens}}, {{valores}}).
 */
public enum TemplatePurpose {
    AMOSTRA,
    CONVITE,
    AMOSTRA_VIDEO,
    SITE_FORA_DO_AR,
    SEM_HORARIO,
    VIDEO,
    BENEFICIOS_AMOSTRA,
    BENEFICIOS_VIDEO,
    PROPOSTA
}
