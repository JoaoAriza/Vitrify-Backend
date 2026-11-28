package com.joao.vitrify.outreach.queue;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface QueueItemRepository extends JpaRepository<QueueItem, UUID> {

    List<QueueItem> findByQueueIdOrderByPositionAsc(UUID queueId);

    List<QueueItem> findByQueueIdAndStatusIn(UUID queueId, Collection<QueueItem.Status> statuses);

    Optional<QueueItem> findByQueueIdAndClientId(UUID queueId, UUID clientId);
}
