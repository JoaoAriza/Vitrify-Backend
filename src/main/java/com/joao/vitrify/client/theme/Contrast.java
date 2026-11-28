package com.joao.vitrify.client.theme;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Contraste WCAG 2.x (HANDOFF §4.3): escolhe texto claro ou escuro sobre cada cor do tema
 * e avisa quando nem o melhor dos dois chega a 4.5:1 (AA para texto normal).
 *
 * <p>O frontend tem a mesma conta (contrast.ts) para dar o aviso enquanto a cor é escolhida;
 * a vitrine (fase 3) usa esta.
 */
public final class Contrast {

    public static final double AA_NORMAL_TEXT = 4.5;
    public static final String LIGHT_TEXT = "#ffffff";
    public static final String DARK_TEXT = "#111111";

    private Contrast() {
    }

    /** Cor do texto sobre o fundo e a razão de contraste resultante. */
    public record TextOn(String color, double ratio) {
        public boolean passesAA() {
            return ratio >= AA_NORMAL_TEXT;
        }
    }

    /**
     * @param onPrimary   cor do texto sobre a primária (botões, hero)
     * @param warnings    uma frase por cor do tema que não chega a 4.5:1
     */
    public record Report(String onPrimary, double primaryRatio, String onSecondary, String onAccent,
                         List<String> warnings) {
    }

    public static Report report(Theme theme) {
        List<String> warnings = new ArrayList<>();
        TextOn primary = check("primária", theme.primary(), warnings);
        TextOn secondary = theme.secondary() == null ? null : check("secundária", theme.secondary(), warnings);
        TextOn accent = theme.accent() == null ? null : check("de destaque", theme.accent(), warnings);
        return new Report(primary.color(), primary.ratio(),
                secondary == null ? null : secondary.color(),
                accent == null ? null : accent.color(),
                List.copyOf(warnings));
    }

    private static TextOn check(String name, String hex, List<String> warnings) {
        TextOn best = bestTextOn(hex);
        if (!best.passesAA()) {
            warnings.add(String.format(Locale.ROOT,
                    "Texto sobre a cor %s (%s) fica com contraste %.1f:1 — abaixo de 4.5:1 (WCAG AA).",
                    name, hex, best.ratio()));
        }
        return best;
    }

    public static TextOn bestTextOn(String backgroundHex) {
        double withLight = ratio(LIGHT_TEXT, backgroundHex);
        double withDark = ratio(DARK_TEXT, backgroundHex);
        return withLight >= withDark ? new TextOn(LIGHT_TEXT, floor1(withLight)) : new TextOn(DARK_TEXT, floor1(withDark));
    }

    public static double ratio(String hexA, String hexB) {
        double a = luminance(hexA);
        double b = luminance(hexB);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    /** Mistura duas cores #rrggbb: t = 0 → a, t = 1 → b. */
    public static String mix(String hexA, String hexB, double t) {
        int a = Integer.parseInt(hexA.substring(1), 16);
        int b = Integer.parseInt(hexB.substring(1), 16);
        int r = (int) Math.round(((a >> 16) & 0xff) * (1 - t) + ((b >> 16) & 0xff) * t);
        int g = (int) Math.round(((a >> 8) & 0xff) * (1 - t) + ((b >> 8) & 0xff) * t);
        int bl = (int) Math.round((a & 0xff) * (1 - t) + (b & 0xff) * t);
        return String.format(Locale.ROOT, "#%02x%02x%02x", r, g, bl);
    }

    /** Luminância relativa (WCAG 2.x). */
    public static double luminance(String hex) {
        int rgb = Integer.parseInt(hex.substring(1), 16);
        return 0.2126 * channel((rgb >> 16) & 0xff)
                + 0.7152 * channel((rgb >> 8) & 0xff)
                + 0.0722 * channel(rgb & 0xff);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** Arredonda para baixo: 4.47 vira 4.4, nunca "4.5" passando por AA sem passar. */
    private static double floor1(double value) {
        return Math.floor(value * 10) / 10;
    }
}
