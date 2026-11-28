package com.joao.vitrify.shared.time;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Relógio único do app. A Fila do dia depende de "agora" (janelas, intervalo, virada do dia
 * no fuso do dono): com o relógio injetado, os testes param o tempo numa quarta às 10h em
 * vez de depender da hora em que a suíte roda.
 */
@Configuration(proxyBeanMethods = false)
class ClockConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
