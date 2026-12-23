package com.joao.vitrify.search;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SearchResultRepository extends JpaRepository<SearchResult, UUID> {

    List<SearchResult> findBySearchIdOrderByScoreDescDisplayNameAsc(UUID searchId);

    boolean existsBySearchIdAndPlaceId(UUID searchId, String placeId);

    long countBySearchId(UUID searchId);

    long countBySearchIdAndImportedClientIdIsNotNull(UUID searchId);

    List<SearchResult> findBySearchIdAndIdIn(UUID searchId, Collection<UUID> ids);

    /** O mesmo lugar em todas as buscas em que apareceu. */
    List<SearchResult> findByPlaceId(String placeId);

    long countBySearchIdAndWebsiteKindAndDiscardedFalseAndImportedClientIdIsNull(UUID searchId,
                                                                                LeadScore.WebsiteKind kind);

    /** Em aberto e com a ficha do Google sem horário, entre os destes tipos de site. */
    @Query("""
            select count(r) from SearchResult r
            where r.searchId = :searchId and r.openingHours is null and r.websiteKind in :kinds
              and not r.discarded and r.importedClientId is null""")
    long countWithoutHours(@Param("searchId") UUID searchId, @Param("kinds") Collection<LeadScore.WebsiteKind> kinds);

    /** Com link de site no Google, em aberto, e que o DNS ainda não conferiu desde a data. */
    @Query("""
            select r from SearchResult r
            where r.importedClientId is null and not r.discarded and r.websiteUri is not null
              and (r.siteCheckedAt is null or r.siteCheckedAt < :before)
            order by r.siteCheckedAt nulls first""")
    List<SearchResult> findSitesToCheck(@Param("before") Instant before);

    /** Retenção (termos do Google, §9): não importado com mais de 30 dias sai. */
    @Modifying
    @Query("delete from SearchResult r where r.importedClientId is null and r.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);
}
