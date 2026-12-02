package com.joao.vitrify.client.media;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClientMediaRepository extends JpaRepository<ClientMedia, UUID> {

    /** Na ordem da vitrine: o fundo primeiro (HERO > GALLERY), depois a galeria na ordem de envio. */
    @Query("select m from ClientMedia m where m.clientId = :clientId order by m.slot desc, m.position, m.createdAt")
    List<ClientMedia> findForClient(@Param("clientId") UUID clientId);

    Optional<ClientMedia> findByIdAndClientId(UUID id, UUID clientId);

    long countByClientIdAndSlotAndKind(UUID clientId, ClientMedia.Slot slot, ClientMedia.Kind kind);

    @Query("select coalesce(max(m.position), 0) from ClientMedia m where m.clientId = :clientId and m.slot = :slot")
    int maxPosition(@Param("clientId") UUID clientId, @Param("slot") ClientMedia.Slot slot);
}
