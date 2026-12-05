package com.joao.vitrify.outcome;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.LoggedInIntegrationTest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/**
 * A V23 passa para "WhatsApp não disponível" o que antes era registrado como "Recusou: outro"
 * com essa nota (o caso real: 3 clientes em 04/12/2026). Roda o script de novo sobre dados no
 * formato antigo.
 */
class SemWhatsAppMigrationTests extends LoggedInIntegrationTest {

    @Autowired
    private DataSource dataSource;

    @BeforeEach
    void reset() {
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
    }

    private String client(String name, String phone, String status) {
        return jdbc.queryForObject("""
                insert into client (source, business_name, category, country_code, city, phone_e164, whatsapp_enabled,
                                    locale, theme, status)
                values ('MANUAL', ?, 'Padaria', 'BR', 'Maringá', ?, true, 'pt-BR',
                        '{"primary":"#0f766e","mode":"light","fontPair":"moderna"}', ?)
                returning id::text""", String.class, name, phone, status);
    }

    private void outcome(String clientId, String result, String reason, String note, String at) {
        jdbc.update("""
                insert into outcome (client_id, result, refusal_reason, refusal_note, decided_at)
                values (?::uuid, ?, ?, ?, ?)""", clientId, result, reason, note, Timestamp.from(Instant.parse(at)));
    }

    private Map<String, Object> row(String sql, String id) {
        return jdbc.queryForMap(sql, id);
    }

    private void migrate() {
        ResourceDatabasePopulator script =
                new ResourceDatabasePopulator(new ClassPathResource("db/migration/V23__outcome_sem_whatsapp.sql"));
        script.setSqlScriptEncoding("UTF-8");
        script.execute(dataSource);
    }

    @Test
    void recusaOutroComANotaViraWhatsAppNaoDisponivel() {
        String moved = client("Delicias", "+5544999990001", "RECUSOU");
        outcome(moved, "RECUSOU", "OUTRO", "Whatsapp não disponível", "2026-12-04T13:25:00Z");
        jdbc.update("insert into do_not_contact (phone_e164, reason) values ('+5544999990001', 'Recusou: outro')");
        String other = client("Outra", "+5544999990002", "RECUSOU");
        outcome(other, "RECUSOU", "OUTRO", "Disse que o WhatsApp não é dele", "2026-12-04T13:30:00Z");
        // Registrou a recusa e depois a amostra aceita: o resultado antigo muda, o status fica.
        String later = client("Aceitou depois", "+5544999990003", "AMOSTRA_ACEITA");
        outcome(later, "RECUSOU", "OUTRO", "WhatsApp indisponível.", "2026-12-04T13:00:00Z");
        outcome(later, "AMOSTRA_ACEITA", null, null, "2026-12-04T14:00:00Z");

        migrate();

        assertThat(row("select result, refusal_reason, refusal_note from outcome where client_id = ?::uuid", moved))
                .containsEntry("result", "SEM_WHATSAPP").containsEntry("refusal_reason", null)
                .containsEntry("refusal_note", null);
        assertThat(row("select status, whatsapp_enabled from client where id = ?::uuid", moved))
                .containsEntry("status", "SEM_WHATSAPP").containsEntry("whatsapp_enabled", false);
        assertThat(jdbc.queryForObject("select reason from do_not_contact", String.class))
                .isEqualTo("WhatsApp não disponível");

        assertThat(row("select result, refusal_note from outcome where client_id = ?::uuid", other))
                .containsEntry("result", "RECUSOU").containsEntry("refusal_note", "Disse que o WhatsApp não é dele");
        assertThat(row("select status from client where id = ?::uuid", other)).containsEntry("status", "RECUSOU");

        assertThat(jdbc.queryForList("select result from outcome where client_id = ?::uuid order by decided_at",
                String.class, later)).containsExactly("SEM_WHATSAPP", "AMOSTRA_ACEITA");
        assertThat(row("select status, whatsapp_enabled from client where id = ?::uuid", later))
                .containsEntry("status", "AMOSTRA_ACEITA").containsEntry("whatsapp_enabled", true);
    }
}
