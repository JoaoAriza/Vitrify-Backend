package com.joao.vitrify.showcase.render;

/** HANDOFF §4.4: dois modos de render da mesma vitrine. */
public enum RenderMode {
    /** CSS, fontes e foto em data URI — um HTML só, sem rede. Preview, PNG e vídeo. */
    INLINE,
    /** Assets relativos (assets/style.css, assets/fonts, assets/photo.jpg) — o ZIP publicável. */
    EXPORT
}
