package com.joao.vitrify.showcase.render;

import com.joao.vitrify.client.ServiceItem;
import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
import com.joao.vitrify.client.theme.Theme;
import java.util.List;
import java.util.Map;

/**
 * Foto do cadastro no momento da geração (showcase.data_snapshot). A vitrine de uma versão
 * nunca muda depois: editar o cliente só aparece na próxima versão.
 *
 * @param photoWidth  0 se não há foto
 * @param year        ano do rodapé (© 2026) — fixo na versão, para o HTML ser determinístico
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
        int year) {
}
