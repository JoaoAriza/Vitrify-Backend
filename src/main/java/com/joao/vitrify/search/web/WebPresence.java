package com.joao.vitrify.search.web;

import com.joao.vitrify.search.web.BusinessName.Match;
import com.joao.vitrify.shared.i18n.PlainText;
import java.net.IDN;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Dos resultados de uma busca na web pelo nome do negócio, qual é o site dele, o Instagram e o
 * Facebook — e quais são só sites que listam empresas (guias, avaliações, reservas).
 *
 * <p>O que separa um do outro é o endereço: o site do negócio tem o nome dele no domínio
 * (save-h2o.com); o guia tem o nome na página (locallyirish.ie/business/save-h2o). Então o domínio
 * tem de bater com o nome ({@link BusinessName}) e, para afirmar que é dele, a página precisa ter o
 * telefone ou a cidade. Com o nome e sem a prova, vai como dúvida ({@code sure = false}) para eu
 * conferir: um "tem site" errado esconderia um bom lead.
 *
 * <p>Puro, sem rede nem banco.
 */
public final class WebPresence {

    /**
     * Quem estou procurando.
     *
     * @param category    o ramo, como foi digitado na busca ou no cadastro
     * @param cities      os nomes da cidade (o digitado e o que o Google dá)
     * @param phoneDigits o final do telefone, só números (null se não tem)
     */
    public record Business(String name, String category, List<String> cities, String region, String countryCode,
                           String phoneDigits) {

        private BusinessName toName() {
            List<String> places = new ArrayList<>(cities);
            if (region != null) {
                places.add(region);
            }
            return BusinessName.of(name, category, places, countryCode);
        }
    }

    /** Um resultado da busca (text = o resumo) ou a página inicial aberta (text = ela inteira). */
    public record Page(String url, String title, String text) {
    }

    /** sure = dá para afirmar que é dele; senão, é para conferir. */
    public record Link(String url, boolean sure) {
    }

    /**
     * A página de links dele (Linktree) e os sites para onde ela aponta, já abertos. O que está nela foi ele
     * quem pôs: um endereço com o nome dele, ali, não precisa de outra prova.
     */
    public record Bio(Page page, List<Page> sites) {

        public static final Bio NONE = new Bio(new Page("", "", ""), List.of());
    }

    /** null = não achei. */
    public record Found(Link website, Link instagram, Link facebook) {

        public static final Found NOTHING = new Found(null, null, null);
    }

    private enum Kind { WEBSITE, INSTAGRAM, FACEBOOK }

    /** Endereço aberto em pedaços: a URL da busca pode ter caractere que o java.net.URI recusa. */
    private record Address(String scheme, String host, List<String> path, String query) {

        private static final Pattern URL = Pattern.compile(
                "^(https?)://(?:[^/?#@]*@)?([^/?#:]+)(?::\\d+)?(/[^?#]*)?(?:\\?([^#]*))?.*$", Pattern.CASE_INSENSITIVE);

        static Address of(String url) {
            Matcher m = URL.matcher(url == null ? "" : url.trim());
            if (!m.matches()) {
                return null;
            }
            String host = m.group(2).toLowerCase(Locale.ROOT);
            List<String> path = new ArrayList<>();
            for (String segment : (m.group(3) == null ? "" : m.group(3)).split("/")) {
                if (!segment.isBlank()) {
                    path.add(segment);
                }
            }
            return new Address(m.group(1).toLowerCase(Locale.ROOT), host, path, m.group(4) == null ? "" : m.group(4));
        }

        boolean isOn(String site) {
            return host.equals(site) || host.endsWith("." + site);
        }

        boolean isOn(Collection<String> sites) {
            return sites.stream().anyMatch(this::isOn);
        }

        /** Sites de graça do Google: o dono é a parte depois de /view. */
        boolean isGoogleSites() {
            return host.equals("sites.google.com");
        }

        String segment(int index) {
            return index < path.size() ? path.get(index) : "";
        }

        /** Página inicial: sem caminho, ou só o idioma ou o "index". */
        boolean isHome() {
            return path.isEmpty() || path.size() == 1
                    && path.getFirst().toLowerCase(Locale.ROOT).matches("[a-z]{2}(-[a-z]{2})?|(index|home)(\\.\\w+)?");
        }
    }

    /** Construtores de site: o nome do negócio fica antes do domínio deles (saveh2o.wixsite.com). */
    private static final Set<String> SITE_BUILDERS = Set.of("wixsite.com", "wordpress.com", "blogspot.com", "weebly.com",
            "webnode.page", "webnode.com", "webnode.com.br", "webnode.fr", "webnode.it", "webnode.es", "jimdofree.com",
            "jimdosite.com", "square.site", "godaddysites.com", "squarespace.com", "myshopify.com", "carrd.co",
            "webflow.io", "framer.website", "site123.me", "strikingly.com", "ueniweb.com", "netlify.app", "vercel.app",
            "github.io", "web.app", "pages.dev", "canva.site", "lovable.app",
            "lojavirtualnuvem.com.br", "lojaintegrada.com.br", "tiendanube.com", "nuvemshop.com.br",
            "webador.com", "webador.co.uk", "webador.ie", "yolasite.com", "my-free.website");

    /** "com.br", "co.uk": o domínio é a parte antes destas duas. */
    private static final Set<String> SECOND_LEVEL = Set.of("co", "com", "net", "org", "gov", "edu", "ac", "me", "ltd",
            "plc", "sch", "nhs", "eng", "adv", "med", "odo", "vet", "srv", "ind", "art", "blog", "app", "dev", "eco",
            "log", "tur", "fot", "psi", "nom", "waw", "krakow", "wroclaw", "poznan", "gdansk", "lodz", "katowice",
            "biz", "info", "shop", "sklep");

    private static final Set<String> LISTING_SITES = new HashSet<>();

    static {
        WordList.lines("search/listing-sites.txt").forEach(line -> LISTING_SITES.addAll(List.of(line.split("\\s+"))));
    }

    /** Página só de links, a do "link na bio": não é site, mas pode apontar para o dele. */
    public static final Set<String> BIO_LINKS = Set.of("linktr.ee", "linkin.bio", "beacons.ai", "bio.link", "lnk.bio",
            "bio.site", "taplink.cc");

    /** Rede social que não é Instagram nem Facebook: não é site e não há campo para guardar. */
    private static final Set<String> OTHER_SOCIAL = Set.of("wa.me", "whatsapp.com", "tiktok.com", "linkedin.com",
            "twitter.com", "x.com", "youtube.com", "youtu.be", "vk.com");

    private static final Set<String> INSTAGRAM = Set.of("instagram.com");
    private static final Set<String> FACEBOOK = Set.of("facebook.com", "fb.com");

    /** instagram.com/p/…: uma publicação, não um perfil. */
    private static final Set<String> NOT_PROFILES = Set.of("p", "reel", "reels", "explore", "stories", "accounts", "tv",
            "popular", "about", "developer", "directory", "legal", "web", "direct", "share", "s",
            "groups", "events", "event", "marketplace", "watch", "hashtag", "posts", "photo", "photo.php", "photos",
            "story.php", "permalink.php", "sharer", "sharer.php", "login", "login.php", "help", "policies", "privacy",
            "public", "search", "media", "business", "ads", "gaming", "videos", "video.php", "l.php", "plugins", "dialog",
            "tr", "places", "biz", "notes", "home.php", "wix", "wordpress", "wordpressdotcom", "squarespace", "shopify",
            "godaddy", "weebly", "canva", "instagram", "facebook", "meta", "people", "pages", "profile.php");

    private static final Pattern HANDLE = Pattern.compile("@?([A-Za-z0-9._-]{2,80})");
    private static final Pattern INSTAGRAM_LINK = Pattern.compile("instagram\\.com/([A-Za-z0-9._]{2,30})");
    private static final Pattern FACEBOOK_LINK = Pattern.compile("(?:facebook|fb)\\.com/([A-Za-z0-9.-]{2,80})");

    /** Domínio à venda ou estacionado: existe, mas não é site de ninguém. */
    private static final Pattern PARKED = Pattern.compile("domain (is|may be) for sale|buy this domain|domain for sale"
            + "|this domain is parked|parked free|dominio (esta )?a venda|domaine est a vendre|domain steht zum verkauf");

    private static final Pattern LINK = Pattern.compile("https?://[^\\s\"'<>()\\\\]+");

    private static final Pattern NUMBERS = Pattern.compile("\\d[\\d\\s().\\-/+\\u00a0]{4,}\\d");
    /** Menos texto que isto não serve para dizer que a cidade não aparece na página. */
    private static final int ENOUGH_TEXT = 500;
    /** Limite do cadastro (o mesmo da coluna). */
    private static final int MAX_LINK = 300;
    /** Quantos candidatos a site vale abrir por negócio. */
    private static final int MAX_TO_OPEN = 3;
    /** Quantas páginas de links: a da ficha do Google e, se não for a mesma, uma que a busca achou. */
    private static final int MAX_BIOS = 2;

    private record Candidate(Kind kind, Link link, int weight, Page page) {
    }

    private final Business business;
    private final BusinessName name;
    private final List<Pattern> cities;
    private final List<String> compactCities;

    private WebPresence(Business business) {
        this.business = business;
        this.name = business.toName();
        List<String> names = business.cities().stream().map(PlainText::normalize).filter(c -> c.length() > 1).distinct()
                .toList();
        this.cities = names.stream().map(c -> Pattern.compile("(?<![a-z0-9])" + Pattern.quote(c) + "(?![a-z0-9])")).toList();
        this.compactCities = names.stream().map(c -> c.replaceAll("[^a-z0-9]", "")).filter(c -> c.length() > 2).toList();
    }

    /** O que se pergunta à busca: o nome sem o slogan e a cidade, se já não estiver nele. */
    public static String query(Business business) {
        String main = business.toName().main();
        String city = business.cities().isEmpty() ? "" : business.cities().getFirst();
        return PlainText.normalize(main).contains(PlainText.normalize(city)) ? main : main + " " + city;
    }

    public static Found find(Business business, List<Page> pages) {
        return find(business, pages, Bio.NONE, List.of());
    }

    /**
     * @param pages   o que a busca mostrou, com as páginas iniciais que abri no lugar dos resumos
     * @param bio     a página de links dele ({@link Bio#NONE} se não tem)
     * @param guessed dos endereços de {@link #guesses}, os que abriram
     */
    public static Found find(Business business, List<Page> pages, Bio bio, List<Page> guessed) {
        return new WebPresence(business).find(pages, bio, guessed);
    }

    // ── O que a busca não mostrou ─────────────────────────────────────────────

    /** linktr.ee, beacons.ai…: o negócio ainda precisa de site. */
    public static boolean isBioLink(String url) {
        Address address = Address.of(url);
        return address != null && address.isOn(BIO_LINKS);
    }

    /**
     * As páginas de links que vale abrir: a que ele pôs na ficha do Google e as da busca com o nome dele.
     *
     * @param onGoogle o "site" da ficha, ou o do cadastro (null se não tem)
     */
    public static List<String> biosToOpen(Business business, String onGoogle, List<Page> pages) {
        BusinessName name = business.toName();
        return Stream.concat(Stream.ofNullable(onGoogle).filter(WebPresence::isBioLink),
                        pages.stream().map(Page::url).filter(WebPresence::isBioLink)
                                .filter(url -> name.match(compact(Address.of(url).segment(0))) != Match.NONE))
                .distinct().limit(MAX_BIOS).toList();
    }

    /** A página de links é dele: ou ele a pôs na ficha do Google, ou ela tem o telefone dele (o botão do WhatsApp). */
    public static boolean isOwnBio(Business business, String onGoogle, Page bio) {
        return bio.url().equals(onGoogle) || new WebPresence(business).hasPhone(bio);
    }

    /** Para onde a página de links aponta e pode ser um site, os com o nome dele primeiro. */
    public static List<String> sitesInBio(Business business, Page bio) {
        WebPresence presence = new WebPresence(business);
        return LINK.matcher(bio.text()).results().map(link -> Address.of(link.group()))
                .filter(address -> address != null && canBeSite(address))
                .map(address -> new ToOpen(presence.matchOf(address), home(address)))
                .sorted(Comparator.comparing(ToOpen::match)).map(ToOpen::url).distinct().limit(MAX_TO_OPEN).toList();
    }

    /** Os endereços que o site dele teria, pelo nome; a maioria não existe (ver {@link AddressGuess}). */
    public static List<String> guesses(Business business) {
        return AddressGuess.hosts(business.toName(), business.cities(), business.countryCode());
    }

    // ── O que a busca mostrou ─────────────────────────────────────────────────

    /**
     * As páginas iniciais que vale abrir, da mais parecida com o nome para a menos. O resumo da busca
     * quase nunca tem o telefone, e sem ele quase tudo ficaria para conferir.
     */
    public static List<String> sitesToOpen(Business business, List<Page> pages) {
        WebPresence presence = new WebPresence(business);
        return pages.stream().map(presence::toOpen).filter(Objects::nonNull)
                .sorted(Comparator.comparing(ToOpen::match)) // empatou: a ordem da busca
                .map(ToOpen::url).distinct().limit(MAX_TO_OPEN).toList();
    }

    /**
     * Troca o que a busca mostrou de um site pela página inicial dele, que diz mais. Fica só a página de
     * dentro que já era prova sozinha. Se a inicial veio quase vazia (site montado por script), fica tudo.
     */
    public static List<Page> withOpened(Business business, List<Page> pages, Page opened) {
        WebPresence presence = new WebPresence(business);
        boolean readable = opened.text().length() >= ENOUGH_TEXT;
        List<Page> merged = new ArrayList<>();
        String title = opened.title();
        int place = -1;
        for (Page page : pages) {
            Address address = Address.of(page.url());
            if (address == null || !sameSite(home(address), opened.url())) {
                merged.add(page);
                continue;
            }
            if (place < 0) {
                place = merged.size(); // guarda a vez dele na ordem da busca
            }
            if (address.isHome()) {
                title += " | " + page.title();
            }
            Candidate candidate = presence.classify(page);
            if (!readable || candidate != null && candidate.link().sure()) {
                merged.add(page);
            }
        }
        merged.add(Math.max(place, 0), new Page(opened.url(), title, opened.text()));
        return merged;
    }

    /** O mesmo endereço, com ou sem "www." e https. */
    public static boolean sameSite(String a, String b) {
        return a.replaceFirst("^https?://(www\\.)?", "").equals(b.replaceFirst("^https?://(www\\.)?", ""));
    }

    private record ToOpen(Match match, String url) {
    }

    private ToOpen toOpen(Page page) {
        Address address = Address.of(page.url());
        if (address == null || !canBeSite(address) || PARKED.matcher(textOf(page)).find()) {
            return null;
        }
        Match match = matchOf(address);
        return match == Match.NONE && !isOwnHomeWithName(address, page) ? null
                : new ToOpen(match, home(address));
    }

    private Found find(List<Page> pages, Bio bio, List<Page> guessed) {
        List<Candidate> candidates = new ArrayList<>();
        for (Page page : bio.sites()) {
            Address address = Address.of(page.url());
            if (address != null && matchOf(address) != Match.NONE && home(address).length() <= MAX_LINK
                    && !PARKED.matcher(textOf(page)).find()) {
                candidates.add(new Candidate(Kind.WEBSITE, new Link(home(address), true), IN_BIO, page));
            }
        }
        Stream.concat(Stream.concat(pages.stream(), bio.sites().stream()).map(this::classify),
                        guessed.stream().map(this::classifyGuess))
                .filter(candidate -> candidate != null && candidate.link().url().length() <= MAX_LINK)
                .forEach(candidates::add);
        Candidate site = best(candidates, Kind.WEBSITE);
        return new Found(linkOf(site),
                profileOf(best(candidates, Kind.INSTAGRAM), site, bio, INSTAGRAM_LINK, "https://www.instagram.com/"),
                profileOf(best(candidates, Kind.FACEBOOK), site, bio, FACEBOOK_LINK, "https://www.facebook.com/"));
    }

    /** O maior peso; empatou, o que a busca pôs antes. */
    private static Candidate best(List<Candidate> candidates, Kind kind) {
        Candidate best = null;
        for (Candidate c : candidates) {
            if (c.kind() == kind && (best == null || c.weight() > best.weight())) {
                best = c;
            }
        }
        return best;
    }

    private static Link linkOf(Candidate candidate) {
        return candidate == null ? null : candidate.link();
    }

    /** O site dele, ou a página de links, aponta para um perfil só: é o dele, mesmo que o @ não tenha o nome. */
    private static Link profileOf(Candidate found, Candidate site, Bio bio, Pattern links, String base) {
        if (found != null && found.link().sure()) {
            return found.link();
        }
        Link inBio = onlyProfile(bio.page(), links, base);
        Link onSite = site != null && site.link().sure() ? onlyProfile(site.page(), links, base) : null;
        return inBio != null ? inBio : onSite != null ? onSite : linkOf(found);
    }

    private static Link onlyProfile(Page page, Pattern links, String base) {
        Set<String> handles = new HashSet<>();
        Matcher m = links.matcher(page.text());
        while (m.find()) {
            String handle = m.group(1).replaceAll("[.-]+$", "");
            if (!NOT_PROFILES.contains(handle.toLowerCase(Locale.ROOT))) {
                handles.add(handle.toLowerCase(Locale.ROOT));
            }
        }
        return handles.size() == 1 ? new Link(base + handles.iterator().next(), true) : null;
    }

    private Candidate classify(Page page) {
        Address address = Address.of(page.url());
        if (address == null) {
            return null;
        }
        if (address.isOn(INSTAGRAM)) {
            return instagram(page, address);
        }
        if (address.isOn(FACEBOOK)) {
            return facebook(page, address);
        }
        return canBeSite(address) ? website(page, address) : null;
    }

    /**
     * O nome no endereço aqui não é pista, porque fui eu que o escrevi: só o telefone prova. O nome inteiro
     * com a cidade fica para conferir (mauropereira.pt é de outro Mauro Pereira, também de Lisboa); uma
     * palavra só, metade do nome ou palavras comuns (dundrum.ie, florista.pt, dublincarwash.ie), nem isso.
     */
    private Candidate classifyGuess(Page page) {
        Candidate candidate = classify(page);
        if (candidate == null || hasPhone(page)) {
            return candidate;
        }
        return candidate.kind() == Kind.WEBSITE && matchOf(Address.of(page.url())) == Match.STRONG
                && hasCity(textOf(page))
                ? new Candidate(Kind.WEBSITE, new Link(candidate.link().url(), false),
                        weight(false, false, Match.STRONG), page)
                : null;
    }

    private static String textOf(Page page) {
        return PlainText.normalize(page.title() + " " + page.text());
    }

    // ── Site ──────────────────────────────────────────────────────────────────

    private static boolean canBeSite(Address address) {
        return !address.isOn(INSTAGRAM) && !address.isOn(FACEBOOK) && !address.isOn(OTHER_SOCIAL)
                && !address.isOn(BIO_LINKS)
                && (address.isGoogleSites() || !address.isOn(LISTING_SITES)) && !isGovernment(address.host());
    }

    private Match matchOf(Address address) {
        return name.match(address.isGoogleSites() ? compact(address.segment(1)) : siteName(address));
    }

    private Candidate website(Page page, Address address) {
        String text = textOf(page);
        if (PARKED.matcher(text).find()) {
            return null;
        }
        Match match = matchOf(address);
        boolean phone = hasPhone(page);
        boolean city = hasCity(text);
        boolean country = isFromCountry(address.host());

        Boolean sure = switch (match) {
            // Nome inteiro no endereço e a cidade na página: é ele. Sem nada disso, só se não deu para ler.
            case STRONG -> phone || city ? Boolean.TRUE : country || text.length() < ENOUGH_TEXT ? Boolean.FALSE : null;
            // Uma palavra só pode ser um xará da mesma cidade: só o telefone prova.
            case SINGLE -> phone ? Boolean.TRUE : city || country ? Boolean.FALSE : null;
            case GENERIC -> phone ? Boolean.TRUE : city ? Boolean.FALSE : null;
            // Metade do nome pode ser coincidência com um guia, que também tem o telefone dele lá dentro.
            case PARTIAL -> phone && address.isHome() ? Boolean.TRUE : phone || city ? Boolean.FALSE : null;
            case NONE -> !isOwnHomeWithName(address, page) ? null
                    : phone ? Boolean.TRUE : city ? Boolean.FALSE : null;
        };
        if (sure == null) {
            return null;
        }
        return new Candidate(Kind.WEBSITE, new Link(home(address), sure), weight(sure, phone, match), page);
    }

    /**
     * Sem o nome no domínio, só serve a página inicial de um domínio próprio com o nome no título. Num
     * guia, o negócio está numa página de dentro ou num subdomínio (save-h2o.guia.com).
     */
    private boolean isOwnHomeWithName(Address address, Page page) {
        return address.isHome() && ownerAt(address, labels(address)) == 0 && name.isIn(page.title());
    }

    /** O endereço do site, sem a página de dentro que a busca achou. */
    private static String home(Address address) {
        String site = address.scheme() + "://" + address.host();
        if (address.isGoogleSites()) {
            return site + "/" + address.segment(0) + "/" + address.segment(1);
        }
        return address.isOn("wixsite.com") && !address.path().isEmpty() ? site + "/" + address.segment(0) : site;
    }

    /** "www.save-h2o.co.uk" → "saveh2o"; "saveh2o.wixsite.com" → "saveh2o"; "xn--…" volta a ter acento. */
    private static String siteName(Address address) {
        List<String> labels = labels(address);
        int at = ownerAt(address, labels);
        return at < 0 ? "" : compact(IDN.toUnicode(labels.get(at)));
    }

    private static List<String> labels(Address address) {
        return List.of(address.host().replaceFirst("^www\\.", "").split("\\."));
    }

    /** Qual parte do endereço é o nome do dono; 0 = não há subdomínio antes dela; -1 = nenhuma. */
    private static int ownerAt(Address address, List<String> labels) {
        for (String builder : SITE_BUILDERS) {
            if (address.isOn(builder)) {
                return labels.size() - builder.split("\\.").length - 1;
            }
        }
        int at = labels.size() - 2;
        return at > 0 && labels.getLast().length() == 2 && SECOND_LEVEL.contains(labels.get(at)) ? at - 1 : at;
    }

    private static boolean isGovernment(String host) {
        return host.matches("(.*\\.)?(gov|gouv|gob)(\\.[a-z]{2})?");
    }

    private boolean isFromCountry(String host) {
        if (business.countryCode() == null) {
            return false;
        }
        String code = business.countryCode().toLowerCase(Locale.ROOT);
        return host.endsWith("." + (code.equals("gb") ? "uk" : code));
    }

    // ── Redes ─────────────────────────────────────────────────────────────────

    private Candidate instagram(Page page, Address address) {
        String handle = handle(address.segment(0));
        return handle == null ? null
                : profile(Kind.INSTAGRAM, page, handle, "https://www.instagram.com/" + handle, address.path().size() > 1);
    }

    private Candidate facebook(Page page, Address address) {
        String first = address.segment(0).toLowerCase(Locale.ROOT);
        if (first.equals("profile.php")) {
            Matcher id = Pattern.compile("(?:^|&)id=(\\d+)").matcher(address.query());
            return id.find() ? profile(Kind.FACEBOOK, page, "",
                    "https://www.facebook.com/profile.php?id=" + id.group(1), false) : null;
        }
        // facebook.com/p/Save-H2O-61550001, /people/Save-H2O/61550001, /pages/Save-H2O/123
        if (first.equals("p") && address.path().size() > 1) {
            return profile(Kind.FACEBOOK, page, address.segment(1).replaceAll("-\\d+$", ""),
                    "https://www.facebook.com/p/" + address.segment(1), false);
        }
        if ((first.equals("people") || first.equals("pages")) && address.segment(2).matches("\\d+")) {
            return profile(Kind.FACEBOOK, page, address.segment(1),
                    "https://www.facebook.com/" + first + "/" + address.segment(1) + "/" + address.segment(2), false);
        }
        String handle = handle(address.segment(0));
        return handle == null ? null
                : profile(Kind.FACEBOOK, page, handle, "https://www.facebook.com/" + handle, address.path().size() > 1);
    }

    private static String handle(String segment) {
        Matcher m = HANDLE.matcher(segment);
        return m.matches() && !NOT_PROFILES.contains(m.group(1).toLowerCase(Locale.ROOT)) ? m.group(1) : null;
    }

    /** @param inner é uma publicação do perfil: o título fala dela, não do dono */
    private Candidate profile(Kind kind, Page page, String handle, String url, boolean inner) {
        String compact = compact(handle);
        Match match = name.match(compact);
        if (match == Match.NONE || match == Match.PARTIAL) {
            Match withoutNumber = name.match(compact.replaceAll("\\d+$", ""));
            match = withoutNumber.compareTo(match) < 0 ? withoutNumber : match;
        }
        boolean onlyTitle = !inner && match.compareTo(Match.PARTIAL) >= 0 && name.isIn(profileName(page.title()));
        if (onlyTitle) {
            match = name.isDistinctive() ? Match.STRONG : Match.SINGLE;
        }
        String text = textOf(page);
        boolean phone = hasPhone(page);
        boolean city = hasCity(text)
                || compactCities.stream().anyMatch(compact::contains);
        Boolean sure = switch (match) {
            // O perfil se chama assim, mas o @ não: pode ser um xará da mesma cidade, então só o telefone prova.
            case STRONG -> phone || city && !onlyTitle;
            case SINGLE, GENERIC, PARTIAL -> phone ? Boolean.TRUE : city ? Boolean.FALSE : null;
            case NONE -> null;
        };
        return sure == null ? null : new Candidate(kind, new Link(url, sure), weight(sure, phone, match), page);
    }

    /**
     * "Save H2O (@saveh2o) • Instagram photos and videos" → "Save H2O"; "Dublin Cars on Instagram: Save
     * H2O!" → "Dublin Cars" (o que vem depois é a publicação).
     */
    private static String profileName(String title) {
        return title.replaceAll("\\(@.*", "").replaceAll("(?i)\\s([-|•·]|on instagram|on facebook)(\\W.*|$)", "");
    }

    // ── Provas ────────────────────────────────────────────────────────────────

    private boolean hasCity(String normalized) {
        return cities.stream().anyMatch(city -> city.matcher(normalized).find());
    }

    private boolean hasPhone(Page page) {
        String digits = business.phoneDigits();
        if (digits == null || digits.length() < 6) {
            return false;
        }
        Matcher m = NUMBERS.matcher(page.title() + " \n " + page.text());
        while (m.find()) {
            if (m.group().replaceAll("\\D", "").contains(digits)) {
                return true;
            }
        }
        return false;
    }

    /** Mais que o telefone na página: foi ele quem pôs o link. */
    private static final int IN_BIO = 200;

    private static int weight(boolean sure, boolean phone, Match match) {
        return (sure ? 100 : 0) + (phone ? 10 : 0) + Match.NONE.ordinal() - match.ordinal();
    }

    private static String compact(String value) {
        return PlainText.slug(value, 200).replace("-", "");
    }
}
