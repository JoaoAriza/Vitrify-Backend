package com.joao.vitrify.settings;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettingsService {

    private final AppSettingsRepository settings;

    SettingsService(AppSettingsRepository settings) {
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public AppSettings get() {
        return load();
    }

    /** Trava a linha de configurações até o fim da transação atual (ver lockSingleton). */
    @Transactional
    public AppSettings lockForFirstContact() {
        return settings.lockSingleton()
                .orElseThrow(() -> new IllegalStateException("app_settings sem a linha id = 1 (V1 não aplicada?)"));
    }

    @Transactional
    public AppSettings update(SettingsController.SettingsRequest request) {
        AppSettings current = load();
        current.updateSender(blankToNull(request.senderName()), blankToNull(request.senderCompany()),
                blankToNull(request.signature()));
        current.updateSendLimits(request.dailySendCap(), request.minSendIntervalMinutes() * 60);
        return current;
    }

    private AppSettings load() {
        return settings.findById(AppSettings.SINGLETON_ID)
                .orElseThrow(() -> new IllegalStateException("app_settings sem a linha id = 1 (V1 não aplicada?)"));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
