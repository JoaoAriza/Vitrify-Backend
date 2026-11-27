package com.joao.vitrify.auth;

import com.joao.vitrify.auth.AuthDtos.MeResponse;
import com.joao.vitrify.shared.error.ApiException;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AuthService {

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    AuthService(AppUserRepository users, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = Clock.systemUTC();
    }

    @Transactional
    MeResponse recordLogin(String email) {
        AppUser user = find(email);
        user.registerLogin(clock.instant());
        return MeResponse.of(user);
    }

    @Transactional(readOnly = true)
    MeResponse me(String email) {
        return MeResponse.of(find(email));
    }

    @Transactional
    void changePassword(String email, String currentPassword, String newPassword) {
        AppUser user = find(email);

        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw ApiException.invalidFields(Map.of("currentPassword", "Senha atual incorreta."));
        }
        Optional<String> policyError = PasswordPolicy.validateNew(newPassword);
        if (policyError.isPresent()) {
            throw ApiException.invalidFields(Map.of("newPassword", policyError.get()));
        }
        if (newPassword.equals(currentPassword)) {
            throw ApiException.invalidFields(Map.of("newPassword", "A nova senha precisa ser diferente da atual."));
        }

        user.changePassword(passwordEncoder.encode(newPassword), clock.instant());
    }

    private AppUser find(String email) {
        // Usuário logado que sumiu do banco = sessão inválida → 401.
        return users.findByEmail(AppUser.normalizeEmail(email))
                .orElseThrow(() -> new UsernameNotFoundException("usuário da sessão não existe mais"));
    }
}
