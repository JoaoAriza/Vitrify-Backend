package com.joao.vitrify.client;

import com.joao.vitrify.client.media.ClientMedia;
import com.joao.vitrify.client.theme.Contrast;
import com.joao.vitrify.client.theme.Theme;
import com.joao.vitrify.showcase.TemplateCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;

public final class ClientDtos {

    private ClientDtos() {
    }

    /**
     * Criação e edição. Campos "automáticos" aceitam null:
     * whatsappEnabled (pelo tipo do telefone), locale (pelo país), timeZone (país/DDD).
     */
    public record ClientRequest(
            @NotBlank(message = "Informe o nome do estabelecimento.") @Size(max = 200) String businessName,
            @NotBlank(message = "Informe a categoria.") @Size(max = 120) String category,
            @NotBlank(message = "Escolha o país.") @Size(min = 2, max = 2) String countryCode,
            @Size(max = 120) String region,
            @NotBlank(message = "Informe a cidade.") @Size(max = 120) String city,
            @Size(max = 500) String address,
            @NotBlank(message = "Informe o telefone.") @Size(max = 40) String phone,
            Boolean whatsappEnabled,
            @Email(message = "E-mail inválido.") @Size(max = 254) String email,
            @Size(max = 2048) String website,
            @Size(max = 300) String instagram,
            @Size(max = 300) String facebook,
            @Size(max = 200) String tagline,
            @Size(max = 5000) String about,
            @Size(max = 30, message = "No máximo 30 itens.") List<@Valid ServiceItem> services,
            Map<Weekday, @Size(max = 4) List<@Valid TimeRange>> openingHours,
            @Size(max = 10) String locale,
            @Size(max = 64) String timeZone,
            @NotNull(message = "Defina o tema.") @Valid Theme theme,
            TemplateCode preferredTemplate,
            @Size(max = 5000) String notes,
            /* null = nenhuma (telas antigas não mandam) */
            @Size(max = 40) List<Amenity> amenities,
            /* null = não mostra a nota do Google na vitrine */
            Boolean showGoogleRating,
            /* As caixas "Fundo do topo", "Galeria de fotos" e "Vídeos na galeria"; null = desligada */
            Boolean heroMediaEnabled,
            Boolean galleryPhotosEnabled,
            Boolean galleryVideosEnabled,
            /* "O que dizem os clientes"; null = nenhum (telas antigas não mandam) */
            @Size(max = 6, message = "No máximo 6 depoimentos.") List<@Valid Testimonial> testimonials,
            /* razão social, CNPJ/NIF/VAT, registro: aparece no rodapé da vitrine */
            @Size(max = 300, message = "No máximo 300 caracteres.") String legalInfo,
            /* Vai até o cliente e não recebe ninguém no local; null = pelo ramo (eletricista, encanador) */
            Boolean servesAtCustomer,
            /* o link do Google que leva a um domínio que não existe mais; null = não tem */
            @Size(max = 2048) String deadWebsite,
            /* a ficha do Google não mostra o horário; null = não é o caso */
            Boolean googleHoursMissing) {
    }

    /** Foto ou vídeo do fundo do topo / da galeria (os arquivos já re-encodados). */
    public record MediaItem(
            UUID id,
            ClientMedia.Slot slot,
            ClientMedia.Kind kind,
            int width,
            int height,
            Integer durationMs,
            String url,
            /* só vídeo: o quadro de capa */
            String posterUrl) {

        static MediaItem of(ClientMedia m) {
            String base = "/api/clients/" + m.getClientId() + "/media/" + m.getId();
            return new MediaItem(m.getId(), m.getSlot(), m.getKind(), m.getWidth(), m.getHeight(), m.getDurationMs(),
                    base, m.isVideo() ? base + "/poster" : null);
        }
    }

    public record ClientResponse(
            UUID id,
            ClientSource source,
            String placeId,
            String businessName,
            String category,
            String countryCode,
            String region,
            String city,
            String address,
            String phoneE164,
            String phoneInternational,
            String phoneType,
            boolean whatsappEnabled,
            /* o que o tipo do telefone sugere; diferente de whatsappEnabled = foi forçado */
            boolean whatsappAuto,
            String email,
            String website,
            String instagram,
            String facebook,
            String tagline,
            String about,
            List<ServiceItem> services,
            Map<Weekday, List<TimeRange>> openingHours,
            String locale,
            boolean localeAuto,
            String timeZone,
            boolean timeZoneAuto,
            Theme theme,
            Contrast.Report themeContrast,
            TemplateCode preferredTemplate,
            boolean hasPhoto,
            /* telefone ou place_id na lista "não contatar" */
            boolean doNotContact,
            String notes,
            ClientStatus status,
            Instant createdAt,
            Instant updatedAt,
            List<Amenity> amenities,
            java.math.BigDecimal googleRating,
            Integer googleRatingCount,
            String googleMapsUri,
            boolean showGoogleRating,
            boolean heroMediaEnabled,
            boolean galleryPhotosEnabled,
            boolean galleryVideosEnabled,
            /* fundo do topo primeiro, depois a galeria na ordem de envio */
            List<MediaItem> media,
            List<Testimonial> testimonials,
            String legalInfo,
            boolean servesAtCustomer,
            String deadWebsite,
            boolean googleHoursMissing) {
    }

    public record ClientSummary(
            UUID id,
            ClientSource source,
            String businessName,
            String category,
            String city,
            String countryCode,
            String phoneInternational,
            boolean whatsappEnabled,
            boolean hasPhoto,
            ClientStatus status,
            /* Desde quando está nesse status (data do evento que levou a ele). */
            Instant statusSince,
            Instant updatedAt) {
    }

    /** Página sem expor o PageImpl do Spring Data (o formato dele não é contrato estável). */
    public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages) {

        public static <T> PageResponse<T> of(Page<T> page) {
            return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                    page.getTotalElements(), page.getTotalPages());
        }
    }
}
