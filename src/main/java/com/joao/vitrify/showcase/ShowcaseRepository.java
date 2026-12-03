package com.joao.vitrify.showcase;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ShowcaseRepository extends JpaRepository<Showcase, UUID> {

    Optional<Showcase> findBySlug(String slug);

    List<Showcase> findByClientIdOrderByVersionDesc(UUID clientId);

    List<Showcase> findByClientIdAndVersion(UUID clientId, int version);

    @Query("select s.clientId from Showcase s where s.id = :id")
    Optional<UUID> findClientId(@Param("id") UUID id);

    @Query("select coalesce(max(s.version), 0) from Showcase s where s.clientId = :clientId")
    int maxVersion(@Param("clientId") UUID clientId);

    /** No boot: nada está gerando de verdade, então GERANDO é geração interrompida. */
    @Modifying
    @Query("update Showcase s set s.videoStatus = :error, s.videoError = :message where s.videoStatus = :generating")
    int markInterrupted(@Param("generating") VideoStatus generating, @Param("error") VideoStatus error,
                        @Param("message") String message);

    /** Vídeos a retomar: só da versão mais recente de cada cliente, com tentativas sobrando. */
    @Query("""
            select s.id from Showcase s
            where s.videoStatus in :statuses and s.videoAttempts < :maxAttempts
              and s.version = (select max(s2.version) from Showcase s2 where s2.clientId = s.clientId)
            order by s.createdAt""")
    List<UUID> findResumableVideos(@Param("statuses") Collection<VideoStatus> statuses,
                                   @Param("maxAttempts") int maxAttempts);
}
