package com.joao.vitrify.search.web;

import com.joao.vitrify.search.web.WebPresence.Page;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.util.HtmlUtils;

/**
 * De um HTML qualquer, o que serve para reconhecer o dono: o título, o texto que se lê, para onde os
 * links apontam (o perfil do rodapé, o tel:) e os dados que o site declara (meta e JSON-LD).
 *
 * <p>Uma passada só, sem regex no documento: a página é de um desconhecido, e um HTML torto não pode
 * prender a verificação.
 */
final class HtmlPage {

    static final int MAX_CHARS = 200_000;
    private static final int MAX_TAG = 4_000;

    /** O conteúdo destas não é texto da página. */
    private static final Set<String> NOT_TEXT = Set.of("script", "style", "svg", "template", "iframe");
    private static final Pattern NAME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9-]*");
    /** Os meta que falam do negócio, e não de como desenhar a página. */
    private static final Pattern ABOUT = Pattern.compile("(title|description|site_name|phone|locality|region|address)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern VALUE = Pattern.compile("\\s(?:href|content)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')",
            Pattern.CASE_INSENSITIVE);

    private HtmlPage() {
    }

    static Page parse(String url, String html) {
        StringBuilder text = new StringBuilder();
        String title = "";
        int at = 0;
        while (at < html.length() && text.length() < MAX_CHARS) {
            int open = html.indexOf('<', at);
            if (open < 0) {
                text.append(html, at, html.length());
                break;
            }
            text.append(html, at, open).append(' ');
            if (html.startsWith("<!--", open)) {
                int end = html.indexOf("-->", open + 4);
                at = end < 0 ? html.length() : end + 3;
                continue;
            }
            int close = html.indexOf('>', open);
            if (close < 0) {
                break;
            }
            String tag = html.substring(open + 1, Math.min(close, open + MAX_TAG));
            Matcher m = NAME.matcher(tag);
            String name = m.find() ? m.group().toLowerCase(Locale.ROOT) : "";
            at = close + 1;
            if (name.equals("a") || name.equals("meta") && ABOUT.matcher(tag).find()) {
                Matcher value = VALUE.matcher(tag);
                while (value.find()) {
                    text.append(value.group(1) != null ? value.group(1) : value.group(2)).append(" \n ");
                }
            } else if (NOT_TEXT.contains(name) || name.equals("title")) {
                int end = endOf(name, html, at);
                if (name.equals("title") && title.isEmpty()) {
                    title = html.substring(at, end);
                } else if (tag.toLowerCase(Locale.ROOT).contains("application/ld+json")) {
                    text.append(html.substring(at, end).replace("\\/", "/")).append(" \n ");
                }
                at = end;
            }
        }
        return new Page(url, clean(title), clean(text.substring(0, Math.min(text.length(), MAX_CHARS))));
    }

    /** Onde começa o "</nome"; sem ele, o fim do documento. */
    private static int endOf(String name, String html, int from) {
        int at = html.indexOf("</", from);
        while (at >= 0 && !html.regionMatches(true, at + 2, name, 0, name.length())) {
            at = html.indexOf("</", at + 2);
        }
        return at < 0 ? html.length() : at;
    }

    private static String clean(String value) {
        return HtmlUtils.htmlUnescape(value).replaceAll("[\\s\\u00a0]+", " ").trim();
    }
}
