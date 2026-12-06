package com.joao.vitrify.showcase.render;

import com.joao.vitrify.client.Amenity;
import com.joao.vitrify.client.ServiceItem;
import com.joao.vitrify.client.Testimonial;
import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
import com.joao.vitrify.client.theme.Theme;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Foto do cadastro no momento da geração (showcase.data_snapshot). A vitrine de uma versão
 * nunca muda depois: editar o cliente só aparece na próxima versão.
 *
 * @param photoWidth        0 se não há foto
 * @param year              ano do rodapé (© 2026) — fixo na versão, para o HTML ser determinístico
 * @param amenities         comodidades (aba "Sobre" do Google / cadastro); nulo em versões antigas
 * @param googleRating      nota do Google — só quando o cadastro pede para mostrar; senão nulo
 * @param googleRatingCount quantas avaliações (junto com a nota)
 * @param googleMapsUri     o lugar no Google Maps ("ver as avaliações" e "como chegar")
 * @param media             fundo do topo e galeria (V12); nulo em versões antigas
 * @param testimonials      "O que dizem os clientes", digitados no cadastro (V13); nulo em versões antigas
 * @param legalInfo         razão social, CNPJ/NIF/VAT, registro (V18); nulo se não há ou em versões antigas
 * @param servesAtCustomer  vai até o cliente e não recebe ninguém no local (V26); nulo em versões antigas
 */
public record ShowcaseData(
        String businessName,
        String category,
        String city,
        String region,
        String countryCode,
        String address,
        String phoneE164,
        String phoneDisplay,
        boolean whatsappEnabled,
        String email,
        String website,
        String instagram,
        String facebook,
        String tagline,
        String about,
        List<ServiceItem> services,
        Map<Weekday, List<TimeRange>> openingHours,
        String locale,
        Theme theme,
        boolean hasPhoto,
        int photoWidth,
        int photoHeight,
        int year,
        List<Amenity> amenities,
        BigDecimal googleRating,
        Integer googleRatingCount,
        String googleMapsUri,
        ShowcaseMedia media,
        List<Testimonial> testimonials,
        String legalInfo,
        Boolean servesAtCustomer) {

    /** Sem "atende no cliente" — o formato das versões geradas antes da V26. */
    public ShowcaseData(String businessName, String category, String city, String region, String countryCode,
                        String address, String phoneE164, String phoneDisplay, boolean whatsappEnabled, String email,
                        String website, String instagram, String facebook, String tagline, String about,
                        List<ServiceItem> services, Map<Weekday, List<TimeRange>> openingHours, String locale,
                        Theme theme, boolean hasPhoto, int photoWidth, int photoHeight, int year,
                        List<Amenity> amenities, BigDecimal googleRating, Integer googleRatingCount,
                        String googleMapsUri, ShowcaseMedia media, List<Testimonial> testimonials,
                        String legalInfo) {
        this(businessName, category, city, region, countryCode, address, phoneE164, phoneDisplay, whatsappEnabled,
                email, website, instagram, facebook, tagline, about, services, openingHours, locale, theme, hasPhoto,
                photoWidth, photoHeight, year, amenities, googleRating, googleRatingCount, googleMapsUri, media,
                testimonials, legalInfo, null);
    }

    /** Vai até o cliente (versões antigas não têm o campo: não). */
    public boolean atCustomer() {
        return Boolean.TRUE.equals(servesAtCustomer);
    }

    /** Sem informações legais — o formato das versões geradas antes da V18. */
    public ShowcaseData(String businessName, String category, String city, String region, String countryCode,
                        String address, String phoneE164, String phoneDisplay, boolean whatsappEnabled, String email,
                        String website, String instagram, String facebook, String tagline, String about,
                        List<ServiceItem> services, Map<Weekday, List<TimeRange>> openingHours, String locale,
                        Theme theme, boolean hasPhoto, int photoWidth, int photoHeight, int year,
                        List<Amenity> amenities, BigDecimal googleRating, Integer googleRatingCount,
                        String googleMapsUri, ShowcaseMedia media, List<Testimonial> testimonials) {
        this(businessName, category, city, region, countryCode, address, phoneE164, phoneDisplay, whatsappEnabled,
                email, website, instagram, facebook, tagline, about, services, openingHours, locale, theme, hasPhoto,
                photoWidth, photoHeight, year, amenities, googleRating, googleRatingCount, googleMapsUri, media,
                testimonials, null, null);
    }

    /** Sem mídia de fundo/galeria — o formato das versões geradas antes da V12. */
    public ShowcaseData(String businessName, String category, String city, String region, String countryCode,
                        String address, String phoneE164, String phoneDisplay, boolean whatsappEnabled, String email,
                        String website, String instagram, String facebook, String tagline, String about,
                        List<ServiceItem> services, Map<Weekday, List<TimeRange>> openingHours, String locale,
                        Theme theme, boolean hasPhoto, int photoWidth, int photoHeight, int year,
                        List<Amenity> amenities, BigDecimal googleRating, Integer googleRatingCount,
                        String googleMapsUri) {
        this(businessName, category, city, region, countryCode, address, phoneE164, phoneDisplay, whatsappEnabled,
                email, website, instagram, facebook, tagline, about, services, openingHours, locale, theme, hasPhoto,
                photoWidth, photoHeight, year, amenities, googleRating, googleRatingCount, googleMapsUri, null, null,
                null, null);
    }

    /** A mídia, ou nenhuma (versões antigas não têm o campo). */
    public ShowcaseMedia mediaOrNone() {
        return media == null ? ShowcaseMedia.NONE : media;
    }

    /** Sem o que veio do Google — o formato das versões geradas antes das comodidades. */
    public ShowcaseData(String businessName, String category, String city, String region, String countryCode,
                        String address, String phoneE164, String phoneDisplay, boolean whatsappEnabled, String email,
                        String website, String instagram, String facebook, String tagline, String about,
                        List<ServiceItem> services, Map<Weekday, List<TimeRange>> openingHours, String locale,
                        Theme theme, boolean hasPhoto, int photoWidth, int photoHeight, int year) {
        this(businessName, category, city, region, countryCode, address, phoneE164, phoneDisplay, whatsappEnabled,
                email, website, instagram, facebook, tagline, about, services, openingHours, locale, theme, hasPhoto,
                photoWidth, photoHeight, year, null, null, null, null, null, null, null, null);
    }
}
