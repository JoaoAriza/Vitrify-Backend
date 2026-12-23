package com.joao.vitrify.client;

import com.joao.vitrify.client.theme.Theme;
import com.joao.vitrify.showcase.TemplateCode;
import java.util.List;
import java.util.Map;

/** Campos do cadastro já validados e normalizados pelo {@link ClientService}. */
public record ClientFields(
        String businessName,
        String category,
        String countryCode,
        String region,
        String city,
        String address,
        String phoneE164,
        String phoneType,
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
        String timeZone,
        Theme theme,
        TemplateCode preferredTemplate,
        String notes,
        List<Amenity> amenities,
        boolean showGoogleRating,
        boolean heroMediaEnabled,
        boolean galleryPhotosEnabled,
        boolean galleryVideosEnabled,
        List<Testimonial> testimonials,
        String legalInfo,
        boolean servesAtCustomer,
        String deadWebsite,
        boolean googleHoursMissing) {
}
