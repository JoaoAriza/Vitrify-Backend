package com.joao.vitrify.client;

import java.util.Locale;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ClientRepository extends JpaRepository<Client, UUID>, JpaSpecificationExecutor<Client> {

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
}
