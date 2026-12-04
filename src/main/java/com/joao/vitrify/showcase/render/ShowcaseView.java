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

    /** O aviso de privacidade do rodapé ({@link PrivacyNotice}); sem autoridade = sem o link. */
    public static final class Privacy {
        private final String title;
        private final String controllerLabel;
        private final String controller;
        private final List<String> paragraphs;
        private final String authorityLabel;
        private final String authorityName;
        private final String authorityUrl;

        Privacy(String title, String controllerLabel, String controller, List<String> paragraphs,
                String authorityLabel, String authorityName, String authorityUrl) {
            this.title = title;
            this.controllerLabel = controllerLabel;
            this.controller = controller;
            this.paragraphs = paragraphs;
            this.authorityLabel = authorityLabel;
            this.authorityName = authorityName;
            this.authorityUrl = authorityUrl;
        }

        public String getTitle() {
            return title;
        }

        public String getControllerLabel() {
            return controllerLabel;
        }

        public String getController() {
            return controller;
        }

        public List<String> getParagraphs() {
            return paragraphs;
        }

        public String getAuthorityLabel() {
            return authorityLabel;
        }

        public String getAuthorityName() {
            return authorityName;
        }

        public String getAuthorityUrl() {
            return authorityUrl;
        }
    }

    /** Serviço com preços, descrição e composição opcionais. */
    public static final class Service {
        private final String name;
        private final String description;
        private final List<String> prices;
        private final List<String> includes;

        Service(String name, String description, List<String> prices, List<String> includes) {
            this.name = name;
            this.description = description;
            this.prices = prices;
            this.includes = includes;
        }

        public String getName() {
            return name;
        }

        public String getDescription() {
            return description;
        }

        /** Um por variação ("Carro pequeno €120", "SUV €150"); vazio = sem preço. */
        public List<String> getPrices() {
            return prices;
        }

        public boolean isPriced() {
            return !prices.isEmpty();
        }

        /** O que o serviço inclui, ou o que vem no prato. */
        public List<String> getIncludes() {
            return includes;
        }

        public boolean isDetailed() {
            return !includes.isEmpty();
        }

        /** Numa linha só, como num cardápio: "pão brioche · burger 180 g · cheddar". */
        public String getIncludesText() {
            return String.join(" · ", includes);
        }
    }

    /** Grupo de comodidades: "Opções de serviço" → [Entrega, Para viagem]. */
    public static final class AmenityGroup {
        private final String icon;
        private final String title;
        private final List<String> items;

        AmenityGroup(String icon, String title, List<String> items) {
            this.icon = icon;
            this.title = title;
            this.items = items;
        }

        public String getIcon() {
            return icon;
        }

        public String getTitle() {
            return title;
        }

        public List<String> getItems() {
            return items;
        }
    }

    /** Destaque logo abaixo do topo: ícone, título curto e uma linha. */
    public static final class Highlight {
        private final String icon;
        private final String title;
        private final String text;

        Highlight(String icon, String title, String text) {
            this.icon = icon;
            this.title = title;
            this.text = text;
        }

        public String getIcon() {
            return icon;
        }

        public String getTitle() {
            return title;
        }

        public String getText() {
            return text;
        }
    }

    /** Uma foto ou um vídeo do fundo do topo / da galeria. */
    public static final class Media {
        private final boolean video;
        private final String src;
        private final String poster;
        private final int width;
        private final int height;
        private final String label;

        Media(boolean video, String src, String poster, int width, int height, String label) {
            this.video = video;
            this.src = src;
            this.poster = poster;
            this.width = width;
            this.height = height;
            this.label = label;
        }

        public boolean isVideo() {
            return video;
        }

        public String getSrc() {
            return src;
        }

        /** Vídeo: a capa (data URI no INLINE). */
        public String getPoster() {
            return poster;
        }

        public int getWidth() {
            return width;
        }

        public int getHeight() {
            return height;
        }

        /** Texto alternativo ("Foto 2", "Vídeo 1"); vazio no fundo (decorativo). */
        public String getLabel() {
            return label;
        }
    }

    /** Depoimento: o texto, quem disse e as 5 estrelas (com o texto da nota para leitor de tela). */
    public static final class Testimonial {
        private final String text;
        private final String author;
        private final List<String> stars;
        private final String ratingLabel;

        Testimonial(String text, String author, List<String> stars, String ratingLabel) {
            this.text = text;
            this.author = author;
            this.stars = stars;
            this.ratingLabel = ratingLabel;
        }

        public String getText() {
            return text;
        }

        public String getAuthor() {
            return author;
        }

        public List<String> getStars() {
            return stars;
        }

        public String getRatingLabel() {
            return ratingLabel;
        }
    }

    List<Testimonial> testimonials = List.of();

    public List<Testimonial> getTestimonials() {
        return testimonials;
    }

    public boolean isHasTestimonials() {
        return !testimonials.isEmpty();
    }

    /** Fundo do topo (foto ou vídeo) com o texto por cima; nulo = o topo de sempre do modelo. */
    Media heroBg;
    List<Media> gallery = List.of();
    /** "lazy" no ZIP publicado; nulo no INLINE (o PNG de página inteira não rola até as fotos). */
    String lazyLoading;

    public Media getHeroBg() {
        return heroBg;
    }

    public boolean isHasHeroBg() {
        return heroBg != null;
    }

    public List<Media> getGallery() {
        return gallery;
    }

    public boolean isHasGallery() {
        return !gallery.isEmpty();
    }

    public String getLazyLoading() {
        return lazyLoading;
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
    /** A linha da cidade embaixo do endereço; nula quando o endereço já a diz. */
    String addressCity;
    String legalInfo;
    Privacy privacy;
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
    /** "Cardápio" para comida, "Serviços" para o resto. */
    String servicesTitle;
    /** Comida: a composição sai numa linha ("Vem com…"); no resto, em lista ("O que está incluso"). */
    boolean menu;
    String includesTitle;
    List<Highlight> highlights = List.of();
    List<AmenityGroup> amenityGroups = List.of();
    /** Nota do Google: "4,7", "443 avaliações no Google", as 5 estrelas e o link do lugar. */
    String ratingText;
    String ratingCountText;
    List<String> stars = List.of();
    String reviewsUrl;

    public String getServicesTitle() {
        return servicesTitle;
    }

    public boolean isMenu() {
        return menu;
    }

    public String getIncludesTitle() {
        return includesTitle;
    }

    public List<Highlight> getHighlights() {
        return highlights;
    }

    public boolean isHasHighlights() {
        return !highlights.isEmpty();
    }

    public List<AmenityGroup> getAmenityGroups() {
        return amenityGroups;
    }

    public boolean isHasAmenities() {
        return !amenityGroups.isEmpty();
    }

    public String getRatingText() {
        return ratingText;
    }

    public String getRatingCountText() {
        return ratingCountText;
    }

    public List<String> getStars() {
        return stars;
    }

    public String getReviewsUrl() {
        return reviewsUrl;
    }

    public boolean isHasRating() {
        return ratingText != null;
    }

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

    public String getAddressCity() {
        return addressCity;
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

    /** Razão social, CNPJ/NIF/VAT e registro, se o cadastro tiver. */
    public String getLegalInfo() {
        return legalInfo;
    }

    public Privacy getPrivacy() {
        return privacy;
    }

    public int getYear() {
        return year;
    }
}
