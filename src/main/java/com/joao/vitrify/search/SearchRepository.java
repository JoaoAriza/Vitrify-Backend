package com.joao.vitrify.search;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface SearchRepository extends JpaRepository<Search, UUID> {

    List<Search> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
