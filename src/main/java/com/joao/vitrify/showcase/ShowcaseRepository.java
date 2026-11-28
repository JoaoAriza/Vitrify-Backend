package com.joao.vitrify.showcase;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ShowcaseRepository extends JpaRepository<Showcase, UUID> {

    Optional<Showcase> findBySlug(String slug);

    List<Showcase> findByClientIdOrderByVersionDesc(UUID clientId);

    @Query("select coalesce(max(s.version), 0) from Showcase s where s.clientId = :clientId")
    int maxVersion(@Param("clientId") UUID clientId);
}
