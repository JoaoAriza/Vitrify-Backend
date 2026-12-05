package com.joao.vitrify.search;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Classificação do site e score do lead (HANDOFF §4.2), sem banco nem rede.
 *
 * <p>Score 0–100: sem site +40; site é rede social +30; telefone que provavelmente tem
 * WhatsApp (celular) +20; 20 avaliações ou mais +10.
 */
public final class LeadScore {

    public enum WebsiteKind { NONE, SOCIAL, SITE }

    /** "Site" que na verdade é rede social ou link de bio/WhatsApp: o negócio ainda precisa de site. */
    static final Set<String> SOCIAL_HOSTS = Set.of(
            "instagram.com", "facebook.com", "fb.com", "fb.me", "linktr.ee", "wa.me", "whatsapp.com",
            "tiktok.com", "linkedin.com", "twitter.com", "x.com", "youtube.com", "linkin.bio", "beacons.ai");

    public static final int NO_SITE = 40;
    public static final int SOCIAL_ONLY = 30;
    public static final int MOBILE = 20;
    public static final int REVIEWS = 10;
    public static final int REVIEWS_THRESHOLD = 20;

    private LeadScore() {
    }

    public static WebsiteKind classify(String websiteUri) {
        if (websiteUri == null || websiteUri.isBlank()) {
            return WebsiteKind.NONE;
        }
        String host = host(websiteUri);
        if (host == null) {
            return WebsiteKind.SITE;
        }
        for (String social : SOCIAL_HOSTS) {
            if (host.equals(social) || host.endsWith("." + social)) {
                return WebsiteKind.SOCIAL;
            }
        }
        return WebsiteKind.SITE;
    }

    public static int score(WebsiteKind kind, boolean whatsappLikely, Integer ratingCount) {
        int score = switch (kind) {
            case NONE -> NO_SITE;
            case SOCIAL -> SOCIAL_ONLY;
            case SITE -> 0;
        };
        if (whatsappLikely) {
            score += MOBILE;
        }
        if (ratingCount != null && ratingCount >= REVIEWS_THRESHOLD) {
            score += REVIEWS;
        }
        return Math.min(100, score);
    }

    /** Link de conversa do WhatsApp (wa.me/…, api.whatsapp.com/send…), pelo host de {@link #host}. */
    static boolean isWhatsapp(String host) {
        return host != null && (host.equals("wa.me") || host.equals("whatsapp.com") || host.endsWith(".whatsapp.com"));
    }

    /** Host em minúsculas, sem "www." — null se não der para ler a URL. */
    static String host(String url) {
        try {
            String withScheme = url.contains("://") ? url : "https://" + url;
            String host = URI.create(withScheme.trim()).getHost();
            if (host == null) {
                return null;
            }
            host = host.toLowerCase(Locale.ROOT);
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
