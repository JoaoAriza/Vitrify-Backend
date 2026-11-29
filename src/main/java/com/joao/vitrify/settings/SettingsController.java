package com.joao.vitrify.settings;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.format.DateTimeFormatter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Configurações (HANDOFF §4.8):
 * GET /api/settings — tudo
 * PUT /api/settings — remetente ({{meuNome}}, {{minhaEmpresa}}) e a trava de envio
 * PUT /api/settings/queue — Fila do dia: janelas, geração, diversificação e freio
 * PUT /api/settings/maps — limite local de requisições de busca no Google por mês
 */
@RestController
@RequestMapping("/api/settings")
class SettingsController {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    record SettingsRequest(
            @Size(max = 120) String senderName,
            @Size(max = 120) String senderCompany,
            @Size(max = 500) String signature,
            @Min(value = 1, message = "No mínimo 1 por dia.")
            @Max(value = AppSettings.HARD_DAILY_CAP, message = "No máximo " + AppSettings.HARD_DAILY_CAP + " por dia.")
            int dailySendCap,
            @Min(value = 0, message = "Não pode ser negativo.") @Max(value = 120, message = "No máximo 120 minutos.")
            int minSendIntervalMinutes,
            /* null = mantém (telas antigas não mandam) */
            @Min(value = 1, message = "No mínimo 1 dia.") @Max(value = 90, message = "No máximo 90 dias.")
            Integer noResponseDays) {
    }

    /**
     * @param hardDailyCap o teto fixo do código (a tela mostra o limite do campo)
     * @param ownerTimeZone define o "hoje" do limite diário
     */
    record SettingsResponse(
            String senderName,
            String senderCompany,
            String signature,
            int dailySendCap,
            int minSendIntervalMinutes,
            int hardDailyCap,
            String ownerTimeZone,
            AppSettings.ClientWindow clientWindow,
            AppSettings.OwnerAvailability ownerAvailability,
            String queueGenerationTime,
            int diversityMaxPct,
            int brakeRefusalPct,
            int brakeBlockCount,
            int mapsMonthlyLimitEnterprise,
            int mapsHardLimit,
            int mapsMonthlyLimitEssentials,
            int geocodingHardLimit,
            int noResponseDays) {

        static SettingsResponse of(AppSettings s, int mapsHardLimit, int geocodingHardLimit) {
            return new SettingsResponse(s.getSenderName(), s.getSenderCompany(), s.getSignature(),
                    s.effectiveDailyCap(), s.getMinSendIntervalS() / 60, AppSettings.HARD_DAILY_CAP,
                    s.ownerZone().getId(), s.getClientWindow(), s.getOwnerAvailability(),
                    HH_MM.format(s.getQueueGenerationTime()), s.getDiversityMaxPct(), s.getBrakeRefusalPct(),
                    s.getBrakeBlockCount(), Math.min(s.getMapsMonthlyLimitEnterprise(), mapsHardLimit), mapsHardLimit,
                    Math.min(s.getMapsMonthlyLimitEssentials(), geocodingHardLimit), geocodingHardLimit,
                    s.getNoResponseDays());
        }
    }

    private final SettingsService settings;

    SettingsController(SettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    SettingsResponse get() {
        return SettingsResponse.of(settings.get(), settings.mapsHardLimit(), settings.geocodingHardLimit());
    }

    @PutMapping
    SettingsResponse update(@Valid @RequestBody SettingsRequest request) {
        return SettingsResponse.of(settings.update(request), settings.mapsHardLimit(), settings.geocodingHardLimit());
    }

    record MapsLimitRequest(Integer mapsMonthlyLimitEnterprise, Integer mapsMonthlyLimitEssentials) {
    }

    @PutMapping("/maps")
    SettingsResponse updateMaps(@RequestBody MapsLimitRequest request) {
        return SettingsResponse.of(settings.updateMapsLimit(request.mapsMonthlyLimitEnterprise(), request.mapsMonthlyLimitEssentials()), settings.mapsHardLimit(), settings.geocodingHardLimit());
    }

    @PutMapping("/queue")
    SettingsResponse updateQueue(@RequestBody QueueSettingsRequest request) {
        return SettingsResponse.of(settings.updateQueue(request), settings.mapsHardLimit(), settings.geocodingHardLimit());
    }
}
