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

    /** Retenção (termos do Google, §9): não importado com mais de 30 dias sai. */
    @Modifying
    @Query("delete from SearchResult r where r.importedClientId is null and r.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);
}
