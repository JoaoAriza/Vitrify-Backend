package com.joao.vitrify.settings;

/**
 * De que jeito sai o primeiro contato (Configurações). Cada envio guarda o jeito que usou, para o
 * relatório comparar as respostas.
 *
 * <ul>
 *   <li>IMAGEM: texto + a imagem do site no celular (o padrão).</li>
 *   <li>TEXTO: só texto, perguntando se pode mandar o vídeo.</li>
 *   <li>VIDEO: texto + o vídeo do site já no primeiro contato (teste de dez/2026). A Fila pede
 *       o vídeo sozinha quando o cliente entra nela, e só libera o envio com ele pronto.</li>
 * </ul>
 */
public enum FirstContactMode {
    IMAGEM,
    TEXTO,
    VIDEO
}
