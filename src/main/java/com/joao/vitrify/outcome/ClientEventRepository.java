package com.joao.vitrify.outcome;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ClientEventRepository extends JpaRepository<ClientEvent, UUID> {
}
