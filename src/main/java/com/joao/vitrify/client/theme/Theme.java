package com.joao.vitrify.client.theme;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.Locale;

/**
 * Tema da vitrine, gravado em client.theme (jsonb). Cores sempre #rrggbb.
 * Secundária e destaque são opcionais (a vitrine deriva da primária quando faltam).
 */
public record Theme(
        @NotBlank(message = "Escolha a cor primária.")
        @Pattern(regexp = HEX, message = "Use o formato #rrggbb.")
        String primary,

        @Pattern(regexp = HEX, message = "Use o formato #rrggbb.")
        String secondary,

        @Pattern(regexp = HEX, message = "Use o formato #rrggbb.")
        String accent,

        @NotNull(message = "Escolha o modo claro ou escuro.")
        ThemeMode mode,

        @NotNull(message = "Escolha o par de fontes.")
        FontPair fontPair) {

    public static final String HEX = "^#[0-9a-fA-F]{6}$";

    /** Cores sempre minúsculas no banco: "#0F766E" e "#0f766e" são o mesmo tema. */
    public Theme normalized() {
        return new Theme(lower(primary), lower(secondary), lower(accent), mode, fontPair);
    }

    private static String lower(String hex) {
        return hex == null || hex.isBlank() ? null : hex.toLowerCase(Locale.ROOT);
    }
}
