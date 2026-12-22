package com.joao.vitrify.search;

import com.joao.vitrify.search.web.WebPresence;
import com.joao.vitrify.search.web.WebPresence.Found;
import com.joao.vitrify.search.web.WebPresence.Link;
import com.joao.vitrify.search.web.WebSearchClient.Provider;
import com.joao.vitrify.shared.web.Urls;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * web_check: o que a verificação na web achou de cada lugar. Vale {@link #FRESH}: o mesmo negócio em
 * outra busca não gasta outra consulta. Endereço que eu disse que não é dele não volta.
 */
@Component
class WebChecks {

    static final Duration FRESH = Duration.ofDays(30);
    /** Como os resultados da busca, some depois de um tempo; fica só o que eu recusei. */
    static final Duration RETENTION = Duration.ofDays(60);

    enum Kind { WEBSITE, INSTAGRAM, FACEBOOK }

    /** provider = quem respondeu a pergunta (a Tavily ou a Exa, de reserva). */
    record Check(String query, Instant checkedAt, Link website, Link instagram, Link facebook, List<String> rejected,
                 Provider provider) {

        Link link(Kind kind) {
            return switch (kind) {
                case WEBSITE -> website;
                case INSTAGRAM -> instagram;
                case FACEBOOK -> facebook;
            };
        }

        /**
         * Como a ficha do Google fica com o que a web disse. O duvidoso não muda nada até eu conferir. A busca
         * lembra de sites que já saíram do ar: achar o mesmo endereço morto da ficha não é achar um site.
         *
         * @param onGoogle o link da ficha (null se não tem)
         */
        LeadScore.WebsiteKind kindWith(LeadScore.WebsiteKind google, String onGoogle) {
            if (isSure(website)
                    && !(google == LeadScore.WebsiteKind.DEAD && Urls.sameHost(website.url(), onGoogle))) {
                return LeadScore.WebsiteKind.SITE;
            }
            return google == LeadScore.WebsiteKind.NONE && (isSure(instagram) || isSure(facebook))
                    ? LeadScore.WebsiteKind.SOCIAL : google;
        }

        static boolean isSure(Link link) {
            return link != null && link.sure();
        }
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    WebChecks(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    boolean isFresh(Check check) {
        return check != null && check.checkedAt().plus(FRESH).isAfter(clock.instant());
    }

    Map<String, Check> find(Collection<String> placeIds) {
        Map<String, Check> found = new HashMap<>();
        if (!placeIds.isEmpty()) {
            jdbc.sql("select * from web_check where place_id in (:ids)")
                    .param("ids", placeIds)
                    .query((rs, n) -> found.put(rs.getString("place_id"), read(rs)))
                    .list();
        }
        return found;
    }

    /** Grava o que veio agora, junto com o que já havia: não achar desta vez não apaga o que eu já tinha. */
    @Transactional
    Check save(String placeId, String query, Found found, Provider provider) {
        Check before = find(List.of(placeId)).get(placeId);
        if (before == null) {
            return store(placeId, new Check(query, clock.instant(), found.website(), found.instagram(), found.facebook(),
                    List.of(), provider));
        }
        return store(placeId, merge(before, found, query, clock.instant(), provider));
    }

    /** O que achei só abrindo páginas, sem nova pergunta: ela, a data e quem respondeu continuam os de antes. */
    @Transactional
    Check add(String placeId, Check before, Found found) {
        return store(placeId, merge(before, found, before.query(), before.checkedAt(), before.provider()));
    }

    private static Check merge(Check before, Found found, String query, Instant at, Provider provider) {
        List<String> rejected = before.rejected();
        return new Check(query, at, merge(before.website(), found.website(), rejected),
                merge(before.instagram(), found.instagram(), rejected),
                merge(before.facebook(), found.facebook(), rejected), rejected, provider);
    }

    /** "É dele" / "Não é dele". null se não há o que decidir (já decidido em outra aba). */
    @Transactional
    Check decide(String placeId, Kind kind, boolean mine) {
        Check check = find(List.of(placeId)).get(placeId);
        Link link = check == null ? null : check.link(kind);
        if (link == null) {
            return null;
        }
        Link decided = mine ? new Link(link.url(), true) : null;
        List<String> rejected = new ArrayList<>(check.rejected());
        if (!mine) {
            rejected.add(link.url());
        }
        return store(placeId, new Check(check.query(), check.checkedAt(),
                kind == Kind.WEBSITE ? decided : check.website(),
                kind == Kind.INSTAGRAM ? decided : check.instagram(),
                kind == Kind.FACEBOOK ? decided : check.facebook(), rejected, check.provider()));
    }

    @Transactional
    int purgeExpired() {
        return jdbc.sql("delete from web_check where checked_at < :limit and rejected = '{}'")
                .param("limit", Timestamp.from(clock.instant().minus(RETENTION)))
                .update();
    }

    static Link merge(Link before, Link now, List<String> rejected) {
        if (now == null || rejected.stream().anyMatch(url -> WebPresence.sameSite(url, now.url()))) {
            return before;
        }
        if (before == null) {
            return now;
        }
        if (before.url().equals(now.url())) {
            return new Link(now.url(), before.sure() || now.sure());
        }
        return before.sure() && !now.sure() ? before : now;
    }

    private Check store(String placeId, Check check) {
        jdbc.sql("""
                        insert into web_check (place_id, query, checked_at, website, website_sure, instagram,
                                               instagram_sure, facebook, facebook_sure, rejected, provider)
                        values (:id, :query, :at, :website, :websiteSure, :instagram, :instagramSure, :facebook,
                                :facebookSure, :rejected, :provider)
                        on conflict (place_id) do update
                           set query = excluded.query, checked_at = excluded.checked_at,
                               website = excluded.website, website_sure = excluded.website_sure,
                               instagram = excluded.instagram, instagram_sure = excluded.instagram_sure,
                               facebook = excluded.facebook, facebook_sure = excluded.facebook_sure,
                               rejected = excluded.rejected, provider = excluded.provider""")
                .param("id", placeId)
                .param("query", check.query())
                .param("at", Timestamp.from(check.checkedAt()))
                .param("website", url(check.website()))
                .param("websiteSure", Check.isSure(check.website()))
                .param("instagram", url(check.instagram()))
                .param("instagramSure", Check.isSure(check.instagram()))
                .param("facebook", url(check.facebook()))
                .param("facebookSure", Check.isSure(check.facebook()))
                .param("rejected", check.rejected().toArray(String[]::new))
                .param("provider", check.provider().name())
                .update();
        return check;
    }

    private static Check read(ResultSet rs) throws SQLException {
        Array rejected = rs.getArray("rejected");
        return new Check(rs.getString("query"), rs.getTimestamp("checked_at").toInstant(),
                link(rs, "website"), link(rs, "instagram"), link(rs, "facebook"),
                List.of((String[]) rejected.getArray()), Provider.valueOf(rs.getString("provider")));
    }

    private static Link link(ResultSet rs, String column) throws SQLException {
        String url = rs.getString(column);
        return url == null ? null : new Link(url, rs.getBoolean(column + "_sure"));
    }

    private static String url(Link link) {
        return link == null ? null : link.url();
    }
}
