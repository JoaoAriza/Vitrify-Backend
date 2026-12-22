package com.joao.vitrify.outreach.template;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.settings.AppSettings;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.web.Urls;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Monta a mensagem de um cliente: template + cadastro + configurações do remetente. */
@Component
public class MessageComposer {

    /** Valores de exemplo para a prévia do editor (sem cliente escolhido). */
    static final String SAMPLE_BUSINESS = "Padaria da Vila";
    static final String SAMPLE_CITY = "Maringá";
    static final String SAMPLE_DEAD_SITE = "padariadavila.com.br";
    private static final Map<String, String> SAMPLE_PROPOSAL = Map.of(
            MessageRenderer.PACOTE, "Site Vitrine",
            MessageRenderer.ITENS, "• Site feito para o celular\n• Botão direto para o WhatsApp",
            MessageRenderer.VALORES, "Criação (pagamento único): R$ 497\nMensalidade (hospedagem e manutenção): R$ 69");

    /**
     * @param link vazio enquanto as vitrines só existem em localhost (o PNG vai no lugar)
     * @throws ApiException 409 se o template usa {{meuNome}}/{{minhaEmpresa}} e o campo está vazio, ou
     *                      {{siteAntigo}} e o cliente não tem site fora do ar
     */
    public String compose(String body, Client client, AppSettings settings, String link) {
        return compose(body, client, settings, link, Map.of());
    }

    /** @param extra as variáveis só desta mensagem (a proposta tem as dela) */
    public String compose(String body, Client client, AppSettings settings, String link, Map<String, String> extra) {
        requireSender(body, settings);
        Map<String, String> values = values(client.getBusinessName(), client.getCity(), settings, link);
        String deadSite = deadSiteOf(client);
        if (deadSite == null && MessageRenderer.variablesIn(body).contains(MessageRenderer.SITE_ANTIGO)) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "O template usa {{siteAntigo}}, e este cliente não tem site fora do ar no cadastro.");
        }
        values.put(MessageRenderer.SITE_ANTIGO, deadSite);
        values.putAll(extra);
        return MessageRenderer.render(body, values);
    }

    /** Prévia no editor: com cliente, os dados dele; sem, valores de exemplo. Nunca falha. */
    public String preview(String body, Client client, AppSettings settings) {
        Map<String, String> values = client == null
                ? values(SAMPLE_BUSINESS, SAMPLE_CITY, settings, "")
                : values(client.getBusinessName(), client.getCity(), settings, "");
        String deadSite = client == null ? null : deadSiteOf(client);
        values.put(MessageRenderer.SITE_ANTIGO, deadSite == null ? SAMPLE_DEAD_SITE : deadSite);
        values.putAll(SAMPLE_PROPOSAL);
        values.putIfAbsent(MessageRenderer.MEU_NOME, "[seu nome]");
        values.putIfAbsent(MessageRenderer.MINHA_EMPRESA, "[sua empresa]");
        return MessageRenderer.render(body, values);
    }

    /** O domínio do site fora do ar, como vai na mensagem ("padaria.com.br"); null se não há o que avisar. */
    public static String deadSiteOf(Client client) {
        return client.hasDeadSite() ? Urls.displayHost(client.getDeadWebsite()).orElse(null) : null;
    }

    private static Map<String, String> values(String business, String city, AppSettings settings, String link) {
        Map<String, String> values = new HashMap<>();
        values.put(MessageRenderer.ESTABELECIMENTO, business);
        values.put(MessageRenderer.CIDADE, city);
        putIfPresent(values, MessageRenderer.MEU_NOME, settings.getSenderName());
        putIfPresent(values, MessageRenderer.MINHA_EMPRESA, settings.getSenderCompany());
        values.put(MessageRenderer.LINK, link == null ? "" : link);
        return values;
    }

    private static void putIfPresent(Map<String, String> values, String key, String value) {
        if (value != null && !value.isBlank()) {
            values.put(key, value);
        }
    }

    private static void requireSender(String body, AppSettings settings) {
        Set<String> used = MessageRenderer.variablesIn(body);
        if (used.contains(MessageRenderer.MEU_NOME) && isBlank(settings.getSenderName())) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "O template usa {{meuNome}}: preencha \"Meu nome\" em Configurações antes de enviar.");
        }
        if (used.contains(MessageRenderer.MINHA_EMPRESA) && isBlank(settings.getSenderCompany())) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "O template usa {{minhaEmpresa}}: preencha \"Minha empresa\" em Configurações antes de enviar.");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
