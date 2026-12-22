package com.joao.vitrify.outreach.template;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Substituição simples de {{variável}} (HANDOFF §4.5). Sem lógica, sem expressão: o texto é
 * do dono, os valores vêm do cadastro e das configurações. Variável desconhecida é erro.
 */
public final class MessageRenderer {

    public static final String ESTABELECIMENTO = "estabelecimento";
    public static final String CIDADE = "cidade";
    public static final String MEU_NOME = "meuNome";
    public static final String MINHA_EMPRESA = "minhaEmpresa";
    public static final String LINK = "link";

    /* só no primeiro contato de quem tem o site fora do ar: o domínio antigo */
    public static final String SITE_ANTIGO = "siteAntigo";

    /* só na proposta: o nome do nível, o que ele inclui e os valores, no idioma do cliente */
    public static final String PACOTE = "pacote";
    public static final String ITENS = "itens";
    public static final String VALORES = "valores";

    /** As dos templates em geral (a proposta troca o link pelas três dela). */
    public static final List<String> VARIABLES = List.of(ESTABELECIMENTO, CIDADE, MEU_NOME, MINHA_EMPRESA, LINK);
    private static final List<String> DEAD_SITE_VARIABLES = List.of(ESTABELECIMENTO, CIDADE, SITE_ANTIGO, MEU_NOME,
            MINHA_EMPRESA, LINK);
    private static final List<String> PROPOSAL_VARIABLES = List.of(ESTABELECIMENTO, CIDADE, PACOTE, ITENS, VALORES,
            MEU_NOME, MINHA_EMPRESA);

    private static final Pattern VARIABLE = Pattern.compile("\\{\\{\\s*([A-Za-z]+)\\s*}}");

    private MessageRenderer() {
    }

    /** Variáveis usadas no texto, na ordem em que aparecem (sem repetir). */
    public static Set<String> variablesIn(String body) {
        Set<String> found = new LinkedHashSet<>();
        Matcher m = VARIABLE.matcher(body == null ? "" : body);
        while (m.find()) {
            found.add(m.group(1));
        }
        return found;
    }

    /** As que valem nesta finalidade (nula = as comuns). */
    public static List<String> variablesFor(TemplatePurpose purpose) {
        return switch (purpose) {
            case PROPOSTA -> PROPOSAL_VARIABLES;
            case SITE_FORA_DO_AR -> DEAD_SITE_VARIABLES;
            case null, default -> VARIABLES;
        };
    }

    public static List<String> unknownVariables(String body, TemplatePurpose purpose) {
        List<String> allowed = variablesFor(purpose);
        List<String> unknown = new ArrayList<>();
        for (String name : variablesIn(body)) {
            if (!allowed.contains(name)) {
                unknown.add(name);
            }
        }
        return unknown;
    }

    /**
     * Troca cada {{variável}} conhecida pelo valor (null vira vazio — ex.: {{link}} enquanto
     * só existe localhost). Variável desconhecida fica como está, para a prévia mostrar o erro.
     * Espaço duplo que sobrar de um valor vazio é colapsado.
     */
    public static String render(String body, Map<String, String> values) {
        Matcher m = VARIABLE.matcher(body);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            boolean known = DEAD_SITE_VARIABLES.contains(name) || PROPOSAL_VARIABLES.contains(name);
            String value = known ? values.getOrDefault(name, "") : m.group();
            m.appendReplacement(out, Matcher.quoteReplacement(value == null ? "" : value));
        }
        m.appendTail(out);
        // Só colapsa espaço duplo. Não mexe em espaço antes de pontuação: o francês usa
        // ("Bonjour !", "Voulez-vous en voir plus ?").
        return out.toString().replaceAll("[ \\t]{2,}", " ").strip();
    }
}
