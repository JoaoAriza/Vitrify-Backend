package com.joao.vitrify.auth;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    /** Recebe o e-mail já normalizado ({@link AppUser#normalizeEmail}). */
    Optional<AppUser> findByEmail(String email);
}
