package com.joao.vitrify.client;

import com.joao.vitrify.shared.i18n.PlainText;
import java.util.Locale;
import java.util.ResourceBundle;

/**
 * As categorias da lista no idioma do cliente (client/i18n/categories_{locale}.properties,
 * UTF-8; o arquivo base é o inglês; a chave é o tipo do Google). Servem para a busca ("car wash,
 * Dublin, Ireland": em português o Google acha só quem escreve em português) e para a vitrine
 * ("Car wash", e não "Lava-rápido", num site em inglês).
 *
 * <p>Quando o nome que acha os negócios na busca não serve na vitrine, o idioma tem também a
 * chave {@code <tipo>.showcase}: em Portugal a busca usa "Advogados", mas na vitrine de uma
 * advogada que trabalha sozinha o plural fica errado, e lá sai "Advocacia".
 *
 * <p>Sem fallback para o idioma da JVM, como nos rótulos da vitrine.
 */
public final class CategoryNames {

    /** O idioma da lista de categorias nas telas do dono. */
    public static final String OWNER_LOCALE = "pt-BR";

    private static final String SHOWCASE_SUFFIX = ".showcase";

    private static final String BUNDLE = "client/i18n/categories";
    private static final ResourceBundle.Control NO_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private CategoryNames() {
    }

    /** O tipo do Google no idioma: "car_wash" → "Autolavaggio". */
    public static String ofType(String type, String languageTag) {
        return bundle(languageTag).getString(type);
    }

    /** A categoria do cadastro na vitrine, no idioma do cliente; digitada fora da lista, fica como está. */
    public static String localized(String category, String languageTag) {
        if (category == null || OWNER_LOCALE.equals(languageTag)) {
            return category;
        }
        ResourceBundle owner = bundle(OWNER_LOCALE);
        return owner.keySet().stream()
                .filter(type -> !type.endsWith(SHOWCASE_SUFFIX) && PlainText.same(owner.getString(type), category))
                .findFirst()
                .map(type -> forShowcase(type, languageTag))
                .orElse(category);
    }

    private static String forShowcase(String type, String languageTag) {
        ResourceBundle bundle = bundle(languageTag);
        String showcaseKey = type + SHOWCASE_SUFFIX;
        return bundle.containsKey(showcaseKey) ? bundle.getString(showcaseKey) : bundle.getString(type);
    }

    private static ResourceBundle bundle(String languageTag) {
        return ResourceBundle.getBundle(BUNDLE, Locale.forLanguageTag(languageTag), NO_FALLBACK);
    }
}
