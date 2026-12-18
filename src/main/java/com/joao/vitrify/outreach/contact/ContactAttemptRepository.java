package com.joao.vitrify.outreach.contact;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContactAttemptRepository extends JpaRepository<ContactAttempt, UUID> {

    /**
     * Primeiros contatos que ocupam vaga no limite do dia: os não desfeitos desde "since", menos os
     * de quem ficou "WhatsApp não disponível" (a mensagem não saiu, a vaga volta).
     */
    @Query("""
            select count(c) from ContactAttempt c
            where c.kind = com.joao.vitrify.outreach.contact.ContactKind.AMOSTRA and c.undone = false
              and c.sentAt >= :since
              and c.clientId not in (select cl.id from Client cl
                                     where cl.status = com.joao.vitrify.client.ClientStatus.SEM_WHATSAPP)""")
    long countFirstContactsTakingSlot(@Param("since") Instant since);

    /**
     * Quando saíram os primeiros contatos depois de "after", do mais recente para o mais antigo, com a
     * mesma conta do limite do dia. É a janela corrida do limite por hora.
     */
    @Query("""
            select c.sentAt from ContactAttempt c
            where c.kind = com.joao.vitrify.outreach.contact.ContactKind.AMOSTRA and c.undone = false
              and c.sentAt > :after
              and c.clientId not in (select cl.id from Client cl
                                     where cl.status = com.joao.vitrify.client.ClientStatus.SEM_WHATSAPP)
            order by c.sentAt desc""")
    List<Instant> firstContactTimesTakingSlot(@Param("after") Instant after);

    Optional<ContactAttempt> findFirstByKindAndUndoneFalseOrderBySentAtDesc(ContactKind kind);

    List<ContactAttempt> findByClientIdOrderBySentAtDesc(UUID clientId);

    boolean existsByClientIdAndKindAndUndoneFalse(UUID clientId, ContactKind kind);

    /** O envio (não desfeito) de um item da Fila do dia — para o "desfazer" da fila. */
    Optional<ContactAttempt> findFirstByQueueItemIdAndUndoneFalseOrderBySentAtDesc(UUID queueItemId);

    /** Primeiro contato já feito para este cliente OU para o mesmo telefone em outro cadastro. */
    @Query("""
            select c from ContactAttempt c
            where c.kind = com.joao.vitrify.outreach.contact.ContactKind.AMOSTRA and c.undone = false
              and (c.clientId = :clientId or c.phoneE164 = :phone)
            order by c.sentAt""")
    List<ContactAttempt> findFirstContactsByClientOrPhone(@Param("clientId") UUID clientId,
                                                         @Param("phone") String phone);

    /** …ou para o mesmo negócio do Google (place_id) em outro cadastro. */
    @Query("""
            select c from ContactAttempt c
            where c.kind = com.joao.vitrify.outreach.contact.ContactKind.AMOSTRA and c.undone = false
              and c.clientId in (select cl.id from Client cl where cl.placeId = :placeId)
            order by c.sentAt""")
    List<ContactAttempt> findFirstContactsByPlaceId(@Param("placeId") String placeId);

    Optional<ContactAttempt> findFirstByClientIdAndKindAndUndoneFalseOrderBySentAtDesc(UUID clientId, ContactKind kind);
}
