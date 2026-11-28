package com.joao.vitrify.settings;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Configurações (HANDOFF §4.8). Nesta fase: remetente ({{meuNome}}, {{minhaEmpresa}}) e a
 * trava de envio. Janelas, geração da fila e freio entram na fase 4b.
 */
@RestController
@RequestMapping("/api/settings")
class SettingsController {

    record SettingsRequest(
            @Size(max = 120) String senderName,
            @Size(max = 120) String senderCompany,
            @Size(max = 500) String signature,
            @Min(value = 1, message = "No mínimo 1 por dia.")
            @Max(value = AppSettings.HARD_DAILY_CAP, message = "No máximo " + AppSettings.HARD_DAILY_CAP + " por dia.")
            int dailySendCap,
            @Min(value = 0, message = "Não pode ser negativo.") @Max(value = 120, message = "No máximo 120 minutos.")
            int minSendIntervalMinutes) {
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
            String ownerTimeZone) {

        static SettingsResponse of(AppSettings s) {
            return new SettingsResponse(s.getSenderName(), s.getSenderCompany(), s.getSignature(),
                    s.effectiveDailyCap(), s.getMinSendIntervalS() / 60, AppSettings.HARD_DAILY_CAP,
                    s.ownerZone().getId());
        }
    }

    private final SettingsService settings;

    SettingsController(SettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    SettingsResponse get() {
        return SettingsResponse.of(settings.get());
    }

    @PutMapping
    SettingsResponse update(@Valid @RequestBody SettingsRequest request) {
        return SettingsResponse.of(settings.update(request));
    }
}
