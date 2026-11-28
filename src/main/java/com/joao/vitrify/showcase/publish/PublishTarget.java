package com.joao.vitrify.showcase.publish;

import com.joao.vitrify.showcase.Showcase;

/**
 * Onde a vitrine fica acessível (HANDOFF §4.4). Hoje só existe {@link LocalOnlyPublishTarget};
 * publicação pública (ex.: Worker na Cloudflare) está fora do escopo, mas o slug já existe
 * para ela — basta outra implementação.
 */
public interface PublishTarget {

    /** URL em que a vitrine abre. Na implementação local, só funciona neste PC e logado. */
    String urlOf(Showcase showcase);

    /** true se a URL abre no celular do cliente (hoje nunca — por isso o PNG no WhatsApp). */
    boolean isPublic();
}
