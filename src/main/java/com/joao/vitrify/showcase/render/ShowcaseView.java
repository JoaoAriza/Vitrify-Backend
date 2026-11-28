package com.joao.vitrify.showcase.render;

import java.util.List;
import java.util.Map;

/**
 * O que os templates leem. Tudo já calculado em Java: o template só exibe (th:text,
 * th:href, th:src — sempre escapados). Getters JavaBean porque o OGNL do Thymeleaf
 * standalone não enxerga os acessores de record.
 */
public final class ShowcaseView {

    /** Linha do horário: "Segunda-feira" → "08:00–12:00, 14:00–18:00". */
    public static final class HourRow {
        private final String day;
        private final String text;
        private final boolean closed;

        HourRow(String day, String text, boolean closed) {
            this.day = day;
            this.text = text;
            this.closed = closed;
        }

        public String getDay() {
            return day;
        }

        public String getText() {
            return text;
        }

        public boolean isClosed() {
            return closed;
        }
    }

    /** Serviço com preço e descrição opcionais. */
    public static final class Service {
        private final String name;
        private final String description;
        private final String price;

        Service(String name, String description, String price) {
            this.name = name;
            this.description = description;
            this.price = price;
        }

        public String getName() {
            return name;
        }

        public String getDescription() {
            return description;
        }

        public String getPrice() {
            return price;
        }
    }

    String lang;
    String title;
    String name;
    String category;
    String tagline;
    List<String> aboutParagraphs;
    List<Service> services;
    List<HourRow> hours;
    String address;
    String cityLine;
    String mapsUrl;
    String phoneDisplay;
    String telUrl;
    String whatsappUrl;
    String email;
    String mailtoUrl;
    String website;
    String websiteDisplay;
    String instagram;
    String instagramDisplay;
    String facebook;
    String primaryCtaUrl;
    String primaryCtaLabel;
    /** WhatsApp abre em aba nova; tel: não (abriria uma aba em branco no desktop). */
    boolean primaryCtaExternal;
    String primaryCtaIcon;
    String ctaText;
    String photoSrc;
    int photoWidth;
    int photoHeight;
    String icon;
    String cssVariables;
    String themeColor;
    String bodyClass;
    String inlineCss;
    Map<String, String> labels;
    int year;

    public String getLang() {
        return lang;
    }

    public String getTitle() {
        return title;
    }

    public String getName() {
        return name;
    }

    public String getCategory() {
        return category;
    }

    public String getTagline() {
        return tagline;
    }

    public List<String> getAboutParagraphs() {
        return aboutParagraphs;
    }

    public boolean isHasAbout() {
        return !aboutParagraphs.isEmpty();
    }

    public List<Service> getServices() {
        return services;
    }

    public boolean isHasServices() {
        return !services.isEmpty();
    }

    public List<HourRow> getHours() {
        return hours;
    }

    public boolean isHasHours() {
        return !hours.isEmpty();
    }

    public String getAddress() {
        return address;
    }

    public String getCityLine() {
        return cityLine;
    }

    public String getMapsUrl() {
        return mapsUrl;
    }

    public String getPhoneDisplay() {
        return phoneDisplay;
    }

    public String getTelUrl() {
        return telUrl;
    }

    public String getWhatsappUrl() {
        return whatsappUrl;
    }

    public String getEmail() {
        return email;
    }

    public String getMailtoUrl() {
        return mailtoUrl;
    }

    public String getWebsite() {
        return website;
    }

    public String getWebsiteDisplay() {
        return websiteDisplay;
    }

    public String getInstagram() {
        return instagram;
    }

    public String getInstagramDisplay() {
        return instagramDisplay;
    }

    public String getFacebook() {
        return facebook;
    }

    public boolean isHasSocial() {
        return website != null || instagram != null || facebook != null;
    }

    public String getPrimaryCtaUrl() {
        return primaryCtaUrl;
    }

    public String getPrimaryCtaLabel() {
        return primaryCtaLabel;
    }

    public boolean isPrimaryCtaExternal() {
        return primaryCtaExternal;
    }

    public String getPrimaryCtaIcon() {
        return primaryCtaIcon;
    }

    public String getCtaText() {
        return ctaText;
    }

    public String getPhotoSrc() {
        return photoSrc;
    }

    public int getPhotoWidth() {
        return photoWidth;
    }

    public int getPhotoHeight() {
        return photoHeight;
    }

    public String getIcon() {
        return icon;
    }

    public String getCssVariables() {
        return cssVariables;
    }

    public String getThemeColor() {
        return themeColor;
    }

    public String getBodyClass() {
        return bodyClass;
    }

    public String getInlineCss() {
        return inlineCss;
    }

    public Map<String, String> getLabels() {
        return labels;
    }

    public int getYear() {
        return year;
    }
}
