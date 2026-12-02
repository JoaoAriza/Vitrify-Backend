package com.joao.vitrify.client;

import com.joao.vitrify.showcase.render.ShowcaseLabels;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/amenities?category=Loja de roupas — as comodidades que valem para o tipo de negócio
 * da categoria, por grupo, com os rótulos em português (os mesmos da vitrine pt-BR). A tela
 * do cadastro mostra só estas; ao salvar, o backend descarta o resto.
 */
@RestController
class AmenityController {

    record Item(Amenity code, String label) {
    }

    record Group(Amenity.Group code, String label, List<Item> items) {
    }

    record Catalog(Amenity.Family family, List<Group> groups) {
    }

    @GetMapping("/api/amenities")
    Catalog catalog(@RequestParam(required = false) String category) {
        Amenity.Family family = Amenity.Family.of(category);
        Map<String, String> labels = ShowcaseLabels.forLocale("pt-BR");
        List<Group> groups = new ArrayList<>();
        for (Amenity.Group group : Amenity.Group.values()) {
            List<Item> items = Amenity.forFamily(family).stream()
                    .filter(a -> a.group() == group)
                    .map(a -> new Item(a, labels.get("amenity." + a.name())))
                    .toList();
            if (!items.isEmpty()) {
                groups.add(new Group(group, labels.get("amenityGroup." + group.name()), items));
            }
        }
        return new Catalog(family, groups);
    }
}
