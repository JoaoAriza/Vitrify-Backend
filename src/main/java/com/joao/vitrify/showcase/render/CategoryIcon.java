package com.joao.vitrify.showcase.render;

import com.joao.vitrify.client.Amenity.Family;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/**
 * Ícone próprio por categoria para o hero sem foto (HANDOFF §4.4: "ícone SVG próprio da
 * categoria — nada de IP de terceiros"). Os desenhos estão em templates/showcase/icons.html,
 * um fragmento por constante (nome em minúsculas).
 *
 * <p>A ordem importa: a primeira palavra-chave que aparecer na categoria vence
 * ("estética automotiva" tem que cair em CARRO antes de "estética" cair em TESOURA).
 */
public enum CategoryIcon {
    // Espaço no começo = início de palavra (a categoria normalizada começa e termina com espaço).
    CARRO(Family.AUTO, "lava rapido", "lava jato", "lava car", "car wash", "estetica automotiva", "automotiv"),
    PADARIA(Family.FOOD, "padaria", "panific", "confeitar", "doceria", "bakery", "panader", "boulanger", "backerei", "baeckerei", "forno"),
    CAFE(Family.FOOD, "cafe", "coffee", "cafeteria"),
    PIZZA(Family.FOOD, "pizza"),
    HAMBURGUER(Family.FOOD, "hamburg", "burger", "lanche"),
    SORVETE(Family.FOOD, "sorvet", "gelat", "acai", "ice cream", "helad"),
    RESTAURANTE(Family.FOOD, "restaurant", "bistro", "cozinha", "comida", "churrasc", "marmit", "food", "trattoria"),
    UNHA(Family.BEAUTY, "manicure", "unha", "nail", "esmalter"),
    TESOURA(Family.BEAUTY, "barbear", "barber", "cabeleir", "salao", "beleza", "hair", "estetica", "beauty", "peluquer"),
    ACADEMIA(Family.FITNESS, "academia", "gym", "fitness", "crossfit", "pilates", "musculac"),
    DENTE(Family.HEALTH, "dentist", "odonto", "dental"),
    PATA(Family.PET, "veterin", " pet", "animal", " vet "),
    CHAVE(Family.AUTO, "oficina", "mecanic", "borrachar", "funilar", "auto center", "repair"),
    FLOR(Family.RETAIL, "flor", "florist", "jardin", "garden"),
    ROUPA(Family.RETAIL, "roupa", " moda", "boutique", "vestuar", "clothing", "fashion"),
    CASA(Family.OFFICE, "imobil", "imove", "corretor", "real estate", "constru"),
    CALCULADORA(Family.OFFICE, "contab", "contador", "account"),
    BALANCA(Family.OFFICE, "advoca", "advog", "lawyer", "juridic", "solicit", "abogad", "avocat", "avvocat",
            "anwalt", "law firm"),
    RAIO(Family.HOME_SERVICES, "eletric", "electric"),
    GOTA(Family.HOME_SERVICES, "encanad", "plumb", "hidraul"),
    LOJA(Family.OTHER);

    private final List<String> keywords;
    /** O tipo de negócio (quais comodidades fazem sentido para ele). */
    private final Family family;

    CategoryIcon(Family family, String... keywords) {
        this.family = family;
        this.keywords = List.of(keywords);
    }

    public Family family() {
        return family;
    }

    /** Nome do fragmento Thymeleaf em icons.html. */
    public String fragment() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static CategoryIcon forCategory(String category) {
        String normalized = normalize(category);
        for (CategoryIcon icon : values()) {
            for (String keyword : icon.keywords) {
                if (normalized.contains(keyword)) {
                    return icon;
                }
            }
        }
        return LOJA;
    }

    private static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String noAccents = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return " " + noAccents.toLowerCase(Locale.ROOT).replace('-', ' ') + " ";
    }
}
