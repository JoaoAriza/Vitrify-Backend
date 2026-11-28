package com.joao.vitrify.showcase.render;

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
    CARRO("lava rapido", "lava jato", "lava car", "car wash", "estetica automotiva", "automotiv"),
    PADARIA("padaria", "panific", "confeitar", "doceria", "bakery", "panader", "boulanger", "backerei", "baeckerei", "forno"),
    CAFE("cafe", "coffee", "cafeteria"),
    PIZZA("pizza"),
    HAMBURGUER("hamburg", "burger", "lanche"),
    SORVETE("sorvet", "gelat", "acai", "ice cream", "helad"),
    RESTAURANTE("restaurant", "bistro", "cozinha", "comida", "churrasc", "marmit", "food", "trattoria"),
    UNHA("manicure", "unha", "nail", "esmalter"),
    TESOURA("barbear", "barber", "cabeleir", "salao", "beleza", "hair", "estetica", "beauty", "peluquer"),
    ACADEMIA("academia", "gym", "fitness", "crossfit", "pilates", "musculac"),
    DENTE("dentist", "odonto", "dental"),
    PATA("veterin", " pet", "animal", " vet "),
    CHAVE("oficina", "mecanic", "borrachar", "funilar", "auto center", "repair"),
    FLOR("flor", "florist", "jardin", "garden"),
    ROUPA("roupa", " moda", "boutique", "vestuar", "clothing", "fashion"),
    CASA("imobil", "imove", "corretor", "real estate", "constru"),
    CALCULADORA("contab", "contador", "account"),
    BALANCA("advoca", "advog", "lawyer", "juridic"),
    RAIO("eletric", "electric"),
    GOTA("encanad", "plumb", "hidraul"),
    LOJA();

    private final List<String> keywords;

    CategoryIcon(String... keywords) {
        this.keywords = List.of(keywords);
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
