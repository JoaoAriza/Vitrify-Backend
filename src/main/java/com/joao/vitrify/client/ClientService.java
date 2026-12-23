package com.joao.vitrify.client;

import com.joao.vitrify.client.ClientDtos.ClientRequest;
import com.joao.vitrify.client.ClientDtos.ClientResponse;
import com.joao.vitrify.client.ClientDtos.ClientSummary;
import com.joao.vitrify.client.ClientDtos.PageResponse;
import com.joao.vitrify.client.media.ClientMediaRepository;
import com.joao.vitrify.client.theme.Contrast;
import com.joao.vitrify.outreach.dnc.DoNotContactService;
import com.joao.vitrify.outreach.phone.PhoneInfo;
import com.joao.vitrify.outreach.phone.PhoneNumbers;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.i18n.CountryCatalog;
import com.joao.vitrify.shared.i18n.CountryInfo;
import com.joao.vitrify.shared.i18n.RegionTimeZones;
import com.joao.vitrify.shared.i18n.SupportedLocales;
import com.joao.vitrify.shared.web.Urls;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientService {

    private final ClientRepository clients;
    private final PhoneNumbers phones;
    private final CountryCatalog countries;
    private final ClientFolders folders;
    private final DoNotContactService doNotContact;
    private final ClientMediaRepository media;

    ClientService(ClientRepository clients, PhoneNumbers phones, CountryCatalog countries, ClientFolders folders,
                  DoNotContactService doNotContact, ClientMediaRepository media) {
        this.clients = clients;
        this.phones = phones;
        this.countries = countries;
        this.folders = folders;
        this.doNotContact = doNotContact;
        this.media = media;
    }

    @Transactional(readOnly = true)
    public PageResponse<ClientSummary> list(String query, ClientStatus status, Instant since, Instant until,
                                            int page, int size) {
        if (since != null && until != null && !since.isBefore(until)) {
            throw ApiException.invalidFields(Map.of("since", "A data inicial precisa ser antes da final."));
        }
        var pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100),
                Sort.by(Sort.Direction.DESC, "updatedAt"));
        var spec = ClientRepository.matching(query)
                .and(ClientRepository.withStatus(status))
                .and(ClientRepository.statusSinceBetween(since, until));
        return PageResponse.of(clients.findAll(spec, pageable).map(this::toSummary));
    }

    @Transactional(readOnly = true)
    public ClientResponse get(UUID id) {
        return toResponse(find(id));
    }

    @Transactional
    public ClientResponse create(ClientRequest request) {
        Client client = Client.manual(validate(request));
        return toResponse(clients.saveAndFlush(client));
    }

    /** Importação de um resultado do Google: as mesmas regras do cadastro manual, origem MAPS. */
    @Transactional
    public ClientResponse createFromMaps(ClientRequest request, String placeId, UUID searchId) {
        return createFromMaps(request, placeId, searchId, GoogleFacts.NONE);
    }

    /** Com o que o Google disse do lugar: nota (mostrada na vitrine se for boa) e link do Maps. */
    @Transactional
    public ClientResponse createFromMaps(ClientRequest request, String placeId, UUID searchId, GoogleFacts facts) {
        Client client = Client.fromMaps(validate(request), placeId, searchId);
        client.attachGoogle(facts, facts.worthShowing());
        return toResponse(clients.saveAndFlush(client));
    }

    /** Nota e link do Maps consultados de novo. Se a nota aparece na vitrine continua comigo. */
    @Transactional
    public ClientResponse refreshGoogle(UUID id, GoogleFacts facts) {
        Client client = find(id);
        client.refreshGoogle(facts);
        return toResponse(clients.saveAndFlush(client));
    }

    @Transactional
    public ClientResponse update(UUID id, ClientRequest request) {
        Client client = find(id);
        client.apply(validate(request));
        return toResponse(clients.saveAndFlush(client));
    }

    @Transactional
    public void delete(UUID id) {
        Client client = find(id);
        clients.delete(client);
        // Só some do disco se o delete do banco for confirmado (vitrines e mídia saem do banco pelo
        // cascade): PNGs, ZIPs, vídeos, a foto e os arquivos do fundo e da galeria.
        folders.deleteAfterCommit(client);
    }

    Client find(UUID id) {
        return clients.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
    }

    // ── Validação e normalização ─────────────────────────────────────────────

    /** Regras que dependem de outras fontes (país, telefone, URLs); o resto é Bean Validation. */
    private ClientFields validate(ClientRequest r) {
        Map<String, String> errors = new LinkedHashMap<>();

        String countryCode = r.countryCode().trim().toUpperCase(Locale.ROOT);
        Optional<CountryInfo> country = countries.find(countryCode);
        if (country.isEmpty()) {
            errors.put("countryCode", "País inválido.");
        }

        PhoneInfo phone = phones.inspect(r.phone(), countryCode);
        if (!phone.valid()) {
            errors.put("phone", "Telefone inválido para o país escolhido. Inclua o DDD (ou o +DDI).");
        }

        String locale = blankToNull(r.locale());
        if (locale == null) {
            locale = countries.defaultLocale(countryCode);
        } else if (!SupportedLocales.isSupported(locale)) {
            errors.put("locale", "Idioma não suportado.");
        }

        String timeZone = blankToNull(r.timeZone());
        if (timeZone == null) {
            timeZone = autoTimeZone(country.orElse(null), r.region(), phone);
        } else if (!isValidZone(timeZone)) {
            errors.put("timeZone", "Fuso horário inválido (use o nome IANA, ex.: America/Sao_Paulo).");
        }

        String website = optionalUrl(r.website(), Urls::website, "website",
                "Link inválido. Use o endereço do site (http ou https).", errors);
        String deadWebsite = optionalUrl(r.deadWebsite(), Urls::website, "deadWebsite",
                "Link inválido. Use o endereço do site (http ou https).", errors);
        String instagram = optionalUrl(r.instagram(), Urls::instagram, "instagram",
                "Informe o @ ou o link do perfil no Instagram.", errors);
        String facebook = optionalUrl(r.facebook(), Urls::facebook, "facebook",
                "Informe o nome ou o link da página no Facebook.", errors);

        Map<Weekday, List<TimeRange>> hours = normalizeHours(r.openingHours(), errors);

        if (!errors.isEmpty()) {
            throw ApiException.invalidFields(errors);
        }

        boolean whatsapp = r.whatsappEnabled() != null ? r.whatsappEnabled() : phone.whatsappLikely();
        List<ServiceItem> services = r.services() == null ? List.of() : r.services().stream()
                .map(s -> new ServiceItem(s.name().trim(), blankToNull(s.description()), blankToNull(s.price()),
                        s.includes().stream().map(ClientService::blankToNull).filter(Objects::nonNull).toList()))
                .toList();

        return new ClientFields(
                r.businessName().trim(),
                r.category().trim(),
                countryCode,
                blankToNull(r.region()),
                r.city().trim(),
                blankToNull(r.address()),
                phone.e164(),
                phone.type(),
                whatsapp,
                blankToNull(r.email()),
                website,
                instagram,
                facebook,
                blankToNull(r.tagline()),
                blankToNull(r.about()),
                services,
                hours,
                locale,
                timeZone,
                r.theme().normalized(),
                r.preferredTemplate(),
                blankToNull(r.notes()),
                // Só as que valem para o tipo de negócio: trocar Padaria por Loja de roupas tira o cardápio.
                r.amenities() == null ? List.of()
                        : r.amenities().stream().filter(java.util.Objects::nonNull)
                                .filter(a -> a.appliesTo(Amenity.Family.of(r.category())))
                                .distinct().sorted().toList(),
                Boolean.TRUE.equals(r.showGoogleRating()),
                Boolean.TRUE.equals(r.heroMediaEnabled()),
                Boolean.TRUE.equals(r.galleryPhotosEnabled()),
                Boolean.TRUE.equals(r.galleryVideosEnabled()),
                r.testimonials() == null ? List.of() : r.testimonials().stream()
                        .map(t -> new Testimonial(t.text().trim(), t.author().trim(), t.rating()))
                        .toList(),
                blankToNull(r.legalInfo()),
                // Sem a resposta (telas antigas, importação sem o sinal do Google), decide o ramo.
                r.servesAtCustomer() != null ? r.servesAtCustomer()
                        : Amenity.Family.of(r.category()) == Amenity.Family.HOME_SERVICES,
                deadWebsite,
                Boolean.TRUE.equals(r.googleHoursMissing()));
    }

    /**
     * País com um fuso só → o do país. Senão, o do estado (Austrália) ou o do prefixo do telefone (DDD
     * no Brasil). Sem nada disso, o fuso principal do país; país fora da tabela e sem DDD → nulo.
     */
    private static String autoTimeZone(CountryInfo country, String region, PhoneInfo phone) {
        if (country != null && country.singleTimeZone()) {
            return country.defaultTimeZone();
        }
        Optional<String> byRegion = country == null ? Optional.empty()
                : RegionTimeZones.find(country.code(), region);
        if (byRegion.isPresent()) {
            return byRegion.get();
        }
        if (phone.valid() && phone.timeZone() != null) {
            return phone.timeZone();
        }
        return country == null ? null : country.defaultTimeZone();
    }

    private static boolean isValidZone(String zone) {
        try {
            ZoneId.of(zone);
            return zone.contains("/");
        } catch (DateTimeException e) {
            return false;
        }
    }

    private static String optionalUrl(String raw, Function<String, Optional<String>> normalizer, String field,
                                      String message, Map<String, String> errors) {
        String value = blankToNull(raw);
        if (value == null) {
            return null;
        }
        Optional<String> normalized = normalizer.apply(value);
        if (normalized.isEmpty()) {
            errors.put(field, message);
            return null;
        }
        return normalized.get();
    }

    private static Map<Weekday, List<TimeRange>> normalizeHours(Map<Weekday, List<TimeRange>> raw,
                                                                Map<String, String> errors) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        Map<Weekday, List<TimeRange>> hours = new EnumMap<>(Weekday.class);
        raw.forEach((day, ranges) -> {
            List<TimeRange> list = ranges == null ? List.of() : List.copyOf(ranges);
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).open().equals(list.get(i).close())) {
                    errors.put("openingHours[" + day + "][" + i + "].close", "Abertura e fechamento iguais.");
                }
            }
            hours.put(day, list);
        });
        return hours;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    // ── Respostas ─────────────────────────────────────────────────────────────

    ClientResponse toResponse(Client c) {
        PhoneInfo phone = phones.inspect(c.getPhoneE164(), c.getCountryCode());
        String autoLocale = countries.defaultLocale(c.getCountryCode());
        String autoZone = autoTimeZone(countries.find(c.getCountryCode()).orElse(null), c.getRegion(), phone);

        return new ClientResponse(
                c.getId(),
                c.getSource(),
                c.getPlaceId(),
                c.getBusinessName(),
                c.getCategory(),
                c.getCountryCode(),
                c.getRegion(),
                c.getCity(),
                c.getAddress(),
                c.getPhoneE164(),
                phone.valid() ? phone.international() : c.getPhoneE164(),
                c.getPhoneType(),
                c.isWhatsappEnabled(),
                PhoneNumbers.isWhatsappLikely(c.getPhoneType()),
                c.getEmail(),
                c.getWebsite(),
                c.getInstagram(),
                c.getFacebook(),
                c.getTagline(),
                c.getAbout(),
                c.getServices(),
                c.getOpeningHours(),
                c.getLocale(),
                c.getLocale().equals(autoLocale),
                c.getTimeZone(),
                Objects.equals(c.getTimeZone(), autoZone),
                c.getTheme(),
                Contrast.report(c.getTheme()),
                c.getPreferredTemplate(),
                c.getPhotoPath() != null,
                doNotContact.isBlocked(c.getPhoneE164(), c.getPlaceId()),
                c.getNotes(),
                c.getStatus(),
                c.getCreatedAt(),
                c.getUpdatedAt(),
                c.getAmenities(),
                c.getGoogleRating(),
                c.getGoogleRatingCount(),
                c.getGoogleMapsUri(),
                c.isShowGoogleRating(),
                c.isHeroMediaEnabled(),
                c.isGalleryPhotosEnabled(),
                c.isGalleryVideosEnabled(),
                media.findForClient(c.getId()).stream().map(ClientDtos.MediaItem::of).toList(),
                c.getTestimonials(),
                c.getLegalInfo(),
                c.isServesAtCustomer(),
                c.getDeadWebsite(),
                c.isGoogleHoursMissing());
    }

    private ClientSummary toSummary(Client c) {
        return new ClientSummary(
                c.getId(),
                c.getSource(),
                c.getBusinessName(),
                c.getCategory(),
                c.getCity(),
                c.getCountryCode(),
                phones.formatInternational(c.getPhoneE164()),
                c.isWhatsappEnabled(),
                c.getPhotoPath() != null,
                c.getStatus(),
                c.getStatusSince(),
                c.getUpdatedAt());
    }
}
