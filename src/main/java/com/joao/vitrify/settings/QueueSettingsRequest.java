package com.joao.vitrify.settings;

import java.util.List;

/**
 * PUT /api/settings/queue — Fila do dia (HANDOFF §4.8 e §4.9). Validado no SettingsService
 * (erros por campo, no formato que a tela destaca).
 *
 * @param clientWindow       dias + faixas no fuso de cada cliente (padrão: seg–sex, 09:00–11:30 e 14:00–17:30)
 * @param ownerAvailability  meu fuso + dias + faixas (padrão: seg–sex, 08:00–19:00 America/Sao_Paulo)
 * @param queueGenerationTime "HH:mm" no meu fuso
 */
public record QueueSettingsRequest(
        Window clientWindow,
        Availability ownerAvailability,
        String queueGenerationTime,
        Integer diversityMaxPct,
        Integer brakeRefusalPct,
        Integer brakeBlockCount) {

    public record Window(List<String> days, List<AppSettings.Slot> slots) {
    }

    public record Availability(String timeZone, List<String> days, List<AppSettings.Slot> slots) {
    }
}
