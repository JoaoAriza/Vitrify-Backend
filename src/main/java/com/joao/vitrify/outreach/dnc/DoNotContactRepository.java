package com.joao.vitrify.outreach.dnc;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DoNotContactRepository extends JpaRepository<DoNotContact, UUID> {

    boolean existsByPhoneE164(String phoneE164);

    boolean existsByPlaceId(String placeId);

    Optional<DoNotContact> findByPhoneE164(String phoneE164);

    Optional<DoNotContact> findByPlaceId(String placeId);

    List<DoNotContact> findAllByOrderByCreatedAtDesc();
}
