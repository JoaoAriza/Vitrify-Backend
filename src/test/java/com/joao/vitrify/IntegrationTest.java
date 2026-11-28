package com.joao.vitrify;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Teste de integração: app inteiro numa porta aleatória + Postgres do Testcontainers.
 * Toda classe com esta anotação reaproveita o mesmo contexto (e o mesmo container).
 *
 * <p>As credenciais do seed são fixas aqui — os testes nunca dependem do .env real.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "app.admin.email=" + IntegrationTest.ADMIN_EMAIL_AS_TYPED,
            "app.admin.password=" + IntegrationTest.ADMIN_SEED_PASSWORD,
            // Fotos dos testes ficam em target/, nunca no storage real.
            "app.storage.root=target/test-storage",
            // Sem fila de vídeo em segundo plano: cada gerar vitrine dispararia minutos de
            // Chromium + FFmpeg. O teste de vídeo chama a geração direto.
            "app.video.worker-enabled=false",
            // Sem agendador da Fila do dia: o relógio é parado e cada chamada à API faz a manutenção.
            "app.queue.scheduler-enabled=false",
            // Nada agendado (fila, retenção): cada teste chama o que precisa.
            "app.scheduling.enabled=false",
            // Teto de cota fixo nos testes (independe do .env).
            "app.places.monthly-limit-enterprise=900",
        })
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class, PlacesMockConfiguration.class})
public @interface IntegrationTest {

    /** Com maiúsculas de propósito: o seed precisa normalizar. */
    String ADMIN_EMAIL_AS_TYPED = "Admin@Vitrify.Test";
    String ADMIN_EMAIL = "admin@vitrify.test";
    String ADMIN_SEED_PASSWORD = "senha-do-seed";
}
