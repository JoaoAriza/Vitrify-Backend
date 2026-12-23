package com.joao.vitrify.client;

import com.joao.vitrify.client.theme.Theme;
import com.joao.vitrify.showcase.TemplateCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Update só das colunas que mudaram (DynamicUpdate): andar o funil não pode regravar, com o valor
 * antigo, um caminho que o {@link ClientFolders} acabou de trocar.
 */
@Entity
@DynamicUpdate
@Table(name = "client")
public class Client {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ClientSource source;

    @Column(name = "place_id")
    private String placeId;

    @Column(name = "search_id")
    private UUID searchId;

    @Column(name = "business_name", nullable = false)
    private String businessName;

    @Column(nullable = false)
    private String category;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "country_code", nullable = false, length = 2)
    private String countryCode;

    private String region;

    @Column(nullable = false)
    private String city;

    private String address;

    @Column(name = "phone_e164", nullable = false)
    private String phoneE164;

    @Column(name = "phone_type")
    private String phoneType;

    @Column(name = "whatsapp_enabled", nullable = false)
    private boolean whatsappEnabled;

    private String email;
    private String website;

    /**
     * O link do Google leva a um domínio que não existe mais (V32). Separado do {@link #website}, que vira link
     * na vitrine: aqui só serve para a mensagem do primeiro contato.
     */
    @Column(name = "dead_website")
    private String deadWebsite;

    /**
     * A ficha do Google não mostra o horário (V35). Não é o mesmo que {@link #openingHours} vazio: posso preencher
     * o do cadastro, que vai para a vitrine, e a ficha continuar sem.
     */
    @Column(name = "google_hours_missing", nullable = false)
    private boolean googleHoursMissing;

    private String instagram;
    private String facebook;
    private String tagline;
    private String about;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<ServiceItem> services = List.of();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "opening_hours")
    private Map<Weekday, List<TimeRange>> openingHours;

    @Column(nullable = false)
    private String locale;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Theme theme;

    @Column(name = "preferred_template")
    private TemplateCode preferredTemplate;

    @Column(name = "photo_path")
    private String photoPath;

    /** Nome da pasta dele no storage ("delicias-da-mari-279d27"). Quem troca é só o {@link ClientFolders}. */
    @Column(nullable = false, updatable = false)
    private String folder;

    @Column(name = "time_zone")
    private String timeZone;

    private String notes;

    /** Razão social, CNPJ/NIF/VAT, registro: o que o rodapé da vitrine diz da empresa (V18). */
    @Column(name = "legal_info", length = 300)
    private String legalInfo;

    /** "O que dizem os clientes": digitados no cadastro, nunca vindos do Google. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<Testimonial> testimonials = List.of();

    /** Comodidades (aba "Sobre" do Google na importação; editáveis). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<Amenity> amenities = List.of();

    /** Do Google, só leitura (GoogleFacts): a nota, quantas avaliações e o lugar no Maps. */
    @Column(name = "google_rating", precision = 2, scale = 1)
    private java.math.BigDecimal googleRating;

    @Column(name = "google_rating_count")
    private Integer googleRatingCount;

    @Column(name = "google_maps_uri")
    private String googleMapsUri;

    @Column(name = "show_google_rating", nullable = false)
    private boolean showGoogleRating;

    /** Vai até o cliente e não recebe ninguém no local (eletricista, encanador…) (V26). */
    @Column(name = "serves_at_customer", nullable = false)
    private boolean servesAtCustomer;

    /** Fundo do topo (foto ou vídeo) com o texto por cima — as caixas do cadastro (V12). */
    @Column(name = "hero_media_enabled", nullable = false)
    private boolean heroMediaEnabled;

    @Column(name = "gallery_photos_enabled", nullable = false)
    private boolean galleryPhotosEnabled;

    @Column(name = "gallery_videos_enabled", nullable = false)
    private boolean galleryVideosEnabled;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ClientStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Desde quando está no status atual, tirado do histórico (view client_status_since, V24). Só
     * leitura: é calculado ao carregar, então depois de mudar o status na mesma transação fica velho.
     */
    @Formula("(select v.status_since from client_status_since v where v.client_id = id)")
    private Instant statusSince;

    protected Client() {
        // JPA
    }

    public static Client manual(ClientFields fields) {
        Client client = new Client();
        client.source = ClientSource.MANUAL;
        client.status = ClientStatus.NOVO;
        client.apply(fields);
        client.folder = ClientFolders.newFolder(client.businessName);
        return client;
    }

    /** Importado de uma busca no Google (HANDOFF §4.2): origem MAPS, com place_id e a busca. */
    public static Client fromMaps(ClientFields fields, String placeId, UUID searchId) {
        Client client = manual(fields);
        client.source = ClientSource.MAPS;
        client.placeId = placeId;
        client.searchId = searchId;
        return client;
    }

    /** Campos editáveis. Origem, place_id, busca e status nunca vêm do formulário. */
    public void apply(ClientFields f) {
        this.businessName = f.businessName();
        this.category = f.category();
        this.countryCode = f.countryCode();
        this.region = f.region();
        this.city = f.city();
        this.address = f.address();
        this.phoneE164 = f.phoneE164();
        this.phoneType = f.phoneType();
        this.whatsappEnabled = f.whatsappEnabled();
        this.email = f.email();
        this.website = f.website();
        this.deadWebsite = f.deadWebsite();
        this.googleHoursMissing = f.googleHoursMissing();
        this.instagram = f.instagram();
        this.facebook = f.facebook();
        this.tagline = f.tagline();
        this.about = f.about();
        this.services = f.services();
        this.openingHours = f.openingHours();
        this.locale = f.locale();
        this.timeZone = f.timeZone();
        this.theme = f.theme();
        this.preferredTemplate = f.preferredTemplate();
        this.notes = f.notes();
        this.amenities = f.amenities();
        // Sem nota do Google não há o que mostrar: a opção só vale com nota.
        this.showGoogleRating = f.showGoogleRating() && googleRating != null;
        // Desligar não apaga a mídia: só tira a parte da próxima versão da vitrine.
        this.heroMediaEnabled = f.heroMediaEnabled();
        this.galleryPhotosEnabled = f.galleryPhotosEnabled();
        this.galleryVideosEnabled = f.galleryVideosEnabled();
        this.testimonials = f.testimonials();
        this.legalInfo = f.legalInfo();
        this.servesAtCustomer = f.servesAtCustomer();
    }

    /** O que veio do Google na importação (não muda pelo formulário). */
    public void attachGoogle(GoogleFacts facts, boolean show) {
        this.googleRating = facts.rating();
        this.googleRatingCount = facts.ratingCount();
        this.googleMapsUri = facts.mapsUri();
        this.showGoogleRating = show && facts.rating() != null;
    }

    /** Consulta de novo ao Google: o que ele não informou desta vez fica como estava. */
    public void refreshGoogle(GoogleFacts facts) {
        if (facts.rating() != null) {
            this.googleRating = facts.rating();
            this.googleRatingCount = facts.ratingCount();
        }
        if (facts.mapsUri() != null) {
            this.googleMapsUri = facts.mapsUri();
        }
    }

    public String getLegalInfo() {
        return legalInfo;
    }

    public List<Testimonial> getTestimonials() {
        return testimonials == null ? List.of() : testimonials;
    }

    public List<Amenity> getAmenities() {
        return amenities == null ? List.of() : amenities;
    }

    public java.math.BigDecimal getGoogleRating() {
        return googleRating;
    }

    public Integer getGoogleRatingCount() {
        return googleRatingCount;
    }

    public String getGoogleMapsUri() {
        return googleMapsUri;
    }

    public boolean isShowGoogleRating() {
        return showGoogleRating;
    }

    public boolean isServesAtCustomer() {
        return servesAtCustomer;
    }

    /** Funil (§4.6): a primeira vitrine tira o cliente de NOVO. Regerar não mexe no status. */
    public void markShowcaseGenerated() {
        if (status == ClientStatus.NOVO) {
            status = ClientStatus.VITRINE_GERADA;
        }
    }

    /** Primeiro contato enviado: o funil anda para ENVIADO (§4.6). */
    public void markFirstContactSent() {
        if (status == ClientStatus.NOVO || status == ClientStatus.VITRINE_GERADA || status == ClientStatus.NA_FILA) {
            status = ClientStatus.ENVIADO;
        }
    }

    /** Entrou na Fila do dia. */
    public void markQueued() {
        if (status == ClientStatus.VITRINE_GERADA) {
            status = ClientStatus.NA_FILA;
        }
    }

    /** Saiu da fila sem envio (pulado, adiado, substituído): volta para o pool. */
    public void unqueue() {
        if (status == ClientStatus.NA_FILA) {
            status = ClientStatus.VITRINE_GERADA;
        }
    }

    /** Já recebeu o primeiro contato (é daqui em diante que resultado e resposta fazem sentido). */
    public boolean wasContacted() {
        return switch (status) {
            case ENVIADO, RESPONDEU, AMOSTRA_ACEITA, VIDEO_ENVIADO, FECHADO, RECUSOU, SEM_RESPOSTA, SEM_WHATSAPP -> true;
            case NOVO, VITRINE_GERADA, NA_FILA -> false;
        };
    }

    /** O cliente respondeu (§4.6): sai de ENVIADO ou de um "sem resposta" que era só demora. */
    public void markResponded() {
        if (status == ClientStatus.ENVIADO || status == ClientStatus.SEM_RESPOSTA) {
            status = ClientStatus.RESPONDEU;
        }
    }

    /**
     * Resultado registrado (§4.6): amostra aceita, fechou, recusou ou WhatsApp não disponível.
     * Registrar "amostra aceita" de novo depois do vídeo enviado não desfaz o envio. Sem WhatsApp,
     * o telefone fica marcado assim (o mesmo campo do cadastro).
     */
    public void applyOutcome(ClientStatus result) {
        if (!wasContacted()) {
            throw new IllegalStateException("resultado antes do primeiro contato");
        }
        switch (result) {
            case AMOSTRA_ACEITA -> {
                if (status != ClientStatus.VIDEO_ENVIADO) {
                    status = ClientStatus.AMOSTRA_ACEITA;
                }
            }
            case SEM_WHATSAPP -> {
                status = result;
                whatsappEnabled = false;
            }
            case FECHADO, RECUSOU, SEM_RESPOSTA -> status = result;
            default -> throw new IllegalArgumentException("resultado inválido: " + result);
        }
    }

    /** Resposta ou resultado registrado por engano: volta à situação de antes, e o WhatsApp também. */
    public void revertAnswer(ClientStatus before) {
        if (status == ClientStatus.SEM_WHATSAPP && before != ClientStatus.SEM_WHATSAPP) {
            whatsappEnabled = true;
        }
        status = before;
    }

    /** O vídeo saiu (só depois do aceite — regra 10). */
    public void markVideoSent() {
        if (status == ClientStatus.AMOSTRA_ACEITA) {
            status = ClientStatus.VIDEO_ENVIADO;
        }
    }

    /** "Desfazer" o envio do vídeo. */
    public void revertVideoSent() {
        if (status == ClientStatus.VIDEO_ENVIADO) {
            status = ClientStatus.AMOSTRA_ACEITA;
        }
    }

    /** "Desfazer" o primeiro contato: volta para antes do envio. */
    public void revertFirstContact() {
        if (status == ClientStatus.ENVIADO) {
            status = ClientStatus.VITRINE_GERADA;
        }
    }

    /** @return o caminho anterior (para apagar o arquivo depois do commit), ou null */
    public String replacePhoto(String newPhotoPath) {
        String previous = this.photoPath;
        this.photoPath = newPhotoPath;
        this.updatedAt = Instant.now();
        return previous;
    }

    /** Foto ou vídeo do fundo/galeria mudou: o cadastro conta como alterado. */
    public void markMediaChanged() {
        this.updatedAt = Instant.now();
    }

    public boolean isHeroMediaEnabled() {
        return heroMediaEnabled;
    }

    public boolean isGalleryPhotosEnabled() {
        return galleryPhotosEnabled;
    }

    public boolean isGalleryVideosEnabled() {
        return galleryVideosEnabled;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public ClientSource getSource() {
        return source;
    }

    public String getPlaceId() {
        return placeId;
    }

    public UUID getSearchId() {
        return searchId;
    }

    public String getBusinessName() {
        return businessName;
    }

    public String getCategory() {
        return category;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public String getRegion() {
        return region;
    }

    public String getCity() {
        return city;
    }

    public String getAddress() {
        return address;
    }

    public String getPhoneE164() {
        return phoneE164;
    }

    public String getPhoneType() {
        return phoneType;
    }

    public boolean isWhatsappEnabled() {
        return whatsappEnabled;
    }

    public String getEmail() {
        return email;
    }

    public String getWebsite() {
        return website;
    }

    public String getDeadWebsite() {
        return deadWebsite;
    }

    /** O primeiro contato fala do site fora do ar. Com um site novo no cadastro, já não há o que avisar. */
    public boolean hasDeadSite() {
        return deadWebsite != null && website == null;
    }

    public boolean isGoogleHoursMissing() {
        return googleHoursMissing;
    }

    /**
     * O primeiro contato fala do horário que falta na ficha. O site fora do ar vem antes (é um erro, não uma
     * falta), e a mensagem oferece um site: para quem já tem um, vale a normal.
     */
    public boolean needsHoursNotice() {
        return googleHoursMissing && deadWebsite == null && website == null;
    }

    public String getInstagram() {
        return instagram;
    }

    public String getFacebook() {
        return facebook;
    }

    public String getTagline() {
        return tagline;
    }

    public String getAbout() {
        return about;
    }

    public List<ServiceItem> getServices() {
        return services;
    }

    public Map<Weekday, List<TimeRange>> getOpeningHours() {
        return openingHours;
    }

    public String getLocale() {
        return locale;
    }

    public Theme getTheme() {
        return theme;
    }

    public TemplateCode getPreferredTemplate() {
        return preferredTemplate;
    }

    public String getPhotoPath() {
        return photoPath;
    }

    public String getFolder() {
        return folder;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public String getNotes() {
        return notes;
    }

    public ClientStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getStatusSince() {
        return statusSince;
    }
}
