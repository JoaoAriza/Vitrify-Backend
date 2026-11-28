package com.joao.vitrify.shared.time;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/** @Async (busca no Google em segundo plano), nas virtual threads do Spring Boot. */
@Configuration(proxyBeanMethods = false)
@EnableAsync
class AsyncConfig {
}
