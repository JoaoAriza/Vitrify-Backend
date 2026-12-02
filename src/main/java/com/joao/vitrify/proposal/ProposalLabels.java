package com.joao.vitrify.proposal;

import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

/**
 * O que cada nível inclui, no idioma do cliente (proposal/i18n/proposal_{locale}.properties,
 * UTF-8; o arquivo base é o inglês). Sem fallback para o idioma da JVM, como nos rótulos da
 * vitrine.
 */
public final class ProposalLabels {

    /** O idioma das telas do dono. */
    public static final String OWNER_LOCALE = "pt-BR";

    private static final String BUNDLE = "proposal/i18n/proposal";
    private static final ResourceBundle.Control NO_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private final ResourceBundle bundle;

    private ProposalLabels(ResourceBundle bundle) {
        this.bundle = bundle;
    }

    public static ProposalLabels forLocale(String languageTag) {
        return new ProposalLabels(ResourceBundle.getBundle(BUNDLE, Locale.forLanguageTag(languageTag), NO_FALLBACK));
    }

    /** Nome do pacote para o cliente ("Site com Agenda e Painel"): nunca "nível 3". */
    public String name(Tier tier) {
        return bundle.getString("tier" + tier.number() + ".name");
    }

    public List<String> items(Tier tier) {
        return List.of(bundle.getString("tier" + tier.number() + ".items").split("\\s*\\|\\s*"));
    }

    /** "Criação (pagamento único): R$ 497" */
    public String setup(String amount) {
        return bundle.getString("setup").replace("{0}", amount);
    }

    /** "Mensalidade (hospedagem e manutenção): R$ 69" */
    public String monthly(String amount) {
        return bundle.getString("monthly").replace("{0}", amount);
    }
}
