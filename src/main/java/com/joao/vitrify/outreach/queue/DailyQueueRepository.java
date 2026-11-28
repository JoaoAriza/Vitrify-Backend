package com.joao.vitrify.outreach.queue;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface DailyQueueRepository extends JpaRepository<DailyQueue, UUID> {

    Optional<DailyQueue> findByQueueDate(LocalDate queueDate);

    /**
     * SELECT … FOR UPDATE na linha da fila do dia (HANDOFF §4.9): todo envio, geração e
     * mudança na fila passa por aqui. Duas abas (ou duas chamadas diretas à API) disputando a
     * última vaga: uma espera a outra terminar e já enxerga o envio dela na contagem.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from DailyQueue q where q.queueDate = :date")
    Optional<DailyQueue> lockByDate(@Param("date") LocalDate date);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from DailyQueue q where q.queueDate < :date and q.status <> "
            + "com.joao.vitrify.outreach.queue.DailyQueue.Status.FECHADA order by q.queueDate")
    List<DailyQueue> lockOpenBefore(@Param("date") LocalDate date);

    /** Cria a fila do dia se ainda não existe — duas abas abrindo juntas não colidem. */
    @Modifying
    @Query(value = """
            insert into daily_queue (queue_date, cap_applied, brake_active, status)
            values (:date, 0, false, 'GERADA') on conflict (queue_date) do nothing""", nativeQuery = true)
    int createIfMissing(@Param("date") LocalDate date);
}
