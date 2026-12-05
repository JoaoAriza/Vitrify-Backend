package com.joao.vitrify.client;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClientRepository extends JpaRepository<Client, UUID>, JpaSpecificationExecutor<Client> {

    /**
     * SELECT … FOR UPDATE: duas gerações de vitrine ao mesmo tempo (dois cliques, duas abas)
     * calculariam a mesma versão; com a linha travada, a segunda espera a primeira.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Client c where c.id = :id")
    Optional<Client> findByIdForUpdate(@Param("id") UUID id);

    /** Pasta do cliente no storage (com a linha travada antes, ela não muda até o commit). */
    @Query("select c.folder from Client c where c.id = :id")
    Optional<String> findFolder(@Param("id") UUID id);

    /** O mesmo negócio do Google já cadastrado (importação não duplica). */
    Optional<Client> findFirstByPlaceId(String placeId);

    /** Busca livre por nome, cidade ou telefone (dígitos). */
    static Specification<Client> matching(String query) {
        if (query == null || query.isBlank()) {
            return (root, cq, cb) -> cb.conjunction();
        }
        String like = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
        String digits = query.replaceAll("\\D", "");
        return (root, cq, cb) -> {
            var byName = cb.like(cb.lower(root.get("businessName")), like);
            var byCity = cb.like(cb.lower(root.get("city")), like);
            if (digits.length() < 3) {
                return cb.or(byName, byCity);
            }
            return cb.or(byName, byCity, cb.like(root.get("phoneE164"), "%" + digits + "%"));
        };
    }

    static Specification<Client> withStatus(ClientStatus status) {
        return (root, cq, cb) -> status == null ? cb.conjunction() : cb.equal(root.get("status"), status);
    }

    /** No status atual desde [since, until): o início entra, o fim não. Os dois são opcionais. */
    static Specification<Client> statusSinceBetween(Instant since, Instant until) {
        return (root, cq, cb) -> {
            var at = root.<Instant>get("statusSince");
            var predicate = cb.conjunction();
            if (since != null) {
                predicate = cb.and(predicate, cb.greaterThanOrEqualTo(at, since));
            }
            if (until != null) {
                predicate = cb.and(predicate, cb.lessThan(at, until));
            }
            return predicate;
        };
    }
}
