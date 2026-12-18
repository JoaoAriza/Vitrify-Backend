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
 * PUT /api/settings — remetente ({{meuNome}}, {{minhaEmpresa}}), a trava de envio e como é o primeiro contato
 * PUT /api/settings/queue — Fila do dia: janelas, geração, diversificação e freio
 * PUT /api/settings/maps — limites locais por mês (buscas, Geocoding e detalhes do Google; verificação na web)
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
            /* 0 = sem limite por hora; null = mantém (telas antigas não mandam) */
            @Min(value = 0, message = "Não pode ser negativo.")
            @Max(value = AppSettings.HARD_DAILY_CAP, message = "No máximo " + AppSettings.HARD_DAILY_CAP + " por hora.")
            Integer hourlySendCap,
            /* null = mantém (telas antigas não mandam) */
            @Min(value = 1, message = "No mínimo 1 dia.") @Max(value = 90, message = "No máximo 90 dias.")
            Integer noResponseDays,
            /* IMAGEM = texto + imagem; TEXTO = só texto pedindo para mandar o vídeo; VIDEO = texto + vídeo;
               null = mantém */
            FirstContactMode firstContactMode) {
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
            int hourlySendCap,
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
            int mapsMonthlyLimitDetails,
            int detailsHardLimit,
            int webSearchMonthlyLimit,
            int webSearchHardLimit,
            int exaMonthlyLimit,
            int exaHardLimit,
            int noResponseDays,
            FirstContactMode firstContactMode) {

        static SettingsResponse of(AppSettings s, SettingsService.HardLimits hard) {
            return new SettingsResponse(s.getSenderName(), s.getSenderCompany(), s.getSignature(),
                    s.effectiveDailyCap(), s.getMinSendIntervalS() / 60, s.getHourlySendCap(),
                    AppSettings.HARD_DAILY_CAP, s.ownerZone().getId(), s.getClientWindow(), s.getOwnerAvailability(),
                    HH_MM.format(s.getQueueGenerationTime()), s.getDiversityMaxPct(), s.getBrakeRefusalPct(),
                    s.getBrakeBlockCount(), Math.min(s.getMapsMonthlyLimitEnterprise(), hard.search()), hard.search(),
                    Math.min(s.getMapsMonthlyLimitEssentials(), hard.geocoding()), hard.geocoding(),
                    Math.min(s.getMapsMonthlyLimitDetails(), hard.details()), hard.details(),
                    Math.min(s.getWebSearchMonthlyLimit(), hard.webSearch()), hard.webSearch(),
                    Math.min(s.getExaMonthlyLimit(), hard.exa()), hard.exa(),
                    s.getNoResponseDays(), s.getFirstContactMode());
        }
    }

    private final SettingsService settings;

    SettingsController(SettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    SettingsResponse get() {
        return response(settings.get());
    }

    @PutMapping
    SettingsResponse update(@Valid @RequestBody SettingsRequest request) {
        return response(settings.update(request));
    }

    record MapsLimitRequest(Integer mapsMonthlyLimitEnterprise, Integer mapsMonthlyLimitEssentials,
                            Integer mapsMonthlyLimitDetails, Integer webSearchMonthlyLimit,
                            Integer exaMonthlyLimit) {
    }

    @PutMapping("/maps")
    SettingsResponse updateMaps(@RequestBody MapsLimitRequest request) {
        return response(settings.updateMapsLimits(request));
    }

    @PutMapping("/queue")
    SettingsResponse updateQueue(@RequestBody QueueSettingsRequest request) {
        return response(settings.updateQueue(request));
    }

    private SettingsResponse response(AppSettings current) {
        return SettingsResponse.of(current, settings.hardLimits());
    }
}
