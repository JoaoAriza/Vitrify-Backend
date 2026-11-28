package com.joao.vitrify.shared.time;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Tarefas agendadas (Fila do dia, retenção dos resultados do Google). Desligadas nos testes
 * ({@code app.scheduling.enabled=false}): lá o relógio é parado e cada teste chama o que precisa.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfig {
}

