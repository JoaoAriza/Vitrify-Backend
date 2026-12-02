package com.joao.vitrify.showcase.render;

import java.util.ArrayList;
import java.util.List;

/**
 * A mídia de uma versão da vitrine (parte do snapshot): só o que estava ligado no cadastro
 * na hora de gerar. Os arquivos são cópias em storage/showcases/{cliente}/v{n}/media/ —
 * trocar a mídia do cliente depois não muda uma versão já gerada.
 *
 * @param hero          fundo do topo com mídia própria (foto ou vídeo); nulo se não há
 * @param heroFromPhoto fundo ligado sem mídia própria: a foto principal vira o fundo
 * @param gallery       fotos e vídeos da galeria, na ordem do cadastro
 */
public record ShowcaseMedia(Item hero, boolean heroFromPhoto, List<Item> gallery) {

    public static final ShowcaseMedia NONE = new ShowcaseMedia(null, false, List.of());

    /**
     * @param file   nome na pasta media/ da versão (hero.jpg, hero.mp4, gallery-3.jpg…)
     * @param poster vídeo: a capa (hero-poster.jpg…); foto: nulo
     */
    public record Item(boolean video, String file, String poster, int width, int height) {
    }

    /** Todos os nomes de arquivo da versão: o que /preview/{slug}/media/ pode servir. */
    public List<String> files() {
        List<String> files = new ArrayList<>();
        List<Item> all = new ArrayList<>();
        if (hero != null) {
            all.add(hero);
        }
        if (gallery != null) {
            all.addAll(gallery);
        }
        for (Item item : all) {
            files.add(item.file());
            if (item.poster() != null) {
                files.add(item.poster());
            }
        }
        return files;
    }
}
