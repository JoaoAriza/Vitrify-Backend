package com.joao.vitrify.outcome;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface OutcomeRepository extends JpaRepository<Outcome, UUID> {

    List<Outcome> findByClientIdOrderByDecidedAtDesc(UUID clientId);

    Optional<Outcome> findFirstByClientIdAndResultOrderByDecidedAtDesc(UUID clientId, Outcome.Result result);
}
