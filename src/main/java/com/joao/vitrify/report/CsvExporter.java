package com.joao.vitrify.report;

import com.joao.vitrify.settings.SettingsService;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Export CSV dos MEUS dados (HANDOFF §4.7): cadastros, envios e resultados. Nunca resultado bruto
 * de busca do Google (search_result fica de fora, termos §9).
 *
 * <p>Formato para o Excel em português: UTF-8 com BOM, ";" como separador, vírgula decimal,
 * datas no meu fuso. Célula que começa com = + - @ (ou tab/CR) ganha um apóstrofo na frente:
 * nome de estabelecimento vindo do Google não pode virar fórmula na planilha (CSV injection).
 */
@Component
class CsvExporter {

    enum Type { clientes, envios, resultados }

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JdbcClient jdbc;
    private final SettingsService settings;

    CsvExporter(JdbcClient jdbc, SettingsService settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public void write(Type type, OutputStream out) throws IOException {
        ZoneId zone = settings.get().ownerZone();
        Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        writer.write('﻿');
        switch (type) {
            case clientes -> {
                row(writer, "id", "nome", "categoria", "pais", "regiao", "cidade", "endereco", "telefone",
                        "whatsapp", "idioma", "status", "origem", "place_id", "criado_em");
                for (List<String> r : jdbc.sql("""
                                select id, business_name, category, country_code, region, city, address, phone_e164,
                                       whatsapp_enabled, locale, status, source, place_id, created_at
                                from client order by created_at""")
                        .query((rs, n) -> List.of(str(rs, 1), str(rs, 2), str(rs, 3), str(rs, 4), str(rs, 5),
                                str(rs, 6), str(rs, 7), str(rs, 8), rs.getBoolean(9) ? "sim" : "não", str(rs, 10),
                                str(rs, 11), str(rs, 12), str(rs, 13), time(rs, 14, zone)))
                        .list()) {
                    row(writer, r);
                }
            }
            case envios -> {
                row(writer, "cliente_id", "cliente", "tipo", "enviado_em", "idioma", "telefone", "desfeito", "mensagem");
                for (List<String> r : jdbc.sql("""
                                select a.client_id, c.business_name, a.kind, a.sent_at, a.locale, a.phone_e164,
                                       a.undone, a.message_rendered
                                from contact_attempt a join client c on c.id = a.client_id order by a.sent_at""")
                        .query((rs, n) -> List.of(str(rs, 1), str(rs, 2), str(rs, 3), time(rs, 4, zone), str(rs, 5),
                                str(rs, 6), rs.getBoolean(7) ? "sim" : "não", str(rs, 8)))
                        .list()) {
                    row(writer, r);
                }
            }
            case resultados -> {
                row(writer, "cliente_id", "cliente", "resultado", "motivo_recusa", "detalhe_recusa", "valor", "moeda",
                        "modelo_escolhido", "decidido_em", "observacoes", "nivel", "mensalidade");
                for (List<String> r : jdbc.sql("""
                                select o.client_id, c.business_name, o.result, o.refusal_reason, o.refusal_note,
                                       o.deal_value, o.currency, o.chosen_template, o.decided_at, o.notes,
                                       o.tier, o.monthly_value
                                from outcome o join client c on c.id = o.client_id order by o.decided_at""")
                        .query((rs, n) -> List.of(str(rs, 1), str(rs, 2), str(rs, 3), str(rs, 4), str(rs, 5),
                                money(rs.getBigDecimal(6)), str(rs, 7), str(rs, 8), time(rs, 9, zone), str(rs, 10),
                                str(rs, 11), money(rs.getBigDecimal(12))))
                        .list()) {
                    row(writer, r);
                }
            }
        }
        writer.flush();
    }

    private static void row(Writer writer, String... cells) throws IOException {
        row(writer, List.of(cells));
    }

    private static void row(Writer writer, List<String> cells) throws IOException {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                writer.write(';');
            }
            writer.write(cell(cells.get(i)));
        }
        writer.write("\r\n");
    }

    /** Aspas quando precisa; apóstrofo antes de quem pareceria fórmula. */
    static String cell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String safe = value;
        char first = safe.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            safe = "'" + safe;
        }
        if (safe.contains(";") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            safe = "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }

    private static String str(ResultSet rs, int column) throws SQLException {
        Object value = rs.getObject(column);
        return value == null ? "" : value.toString();
    }

    private static String time(ResultSet rs, int column, ZoneId zone) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? "" : DATE_TIME.format(ts.toInstant().atZone(zone));
    }

    private static String money(BigDecimal value) {
        return value == null ? "" : value.toPlainString().replace('.', ',');
    }
}
