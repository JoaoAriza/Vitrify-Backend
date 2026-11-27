package com.joao.vitrify.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Primeiro boot: se não existe nenhum usuário, cria o admin com ADMIN_EMAIL / ADMIN_PASSWORD
 * do .env. Com a tabela já populada, não faz nada (o .env deixa de valer para a senha).
 *
 * <p>Nunca loga a senha, o hash nem o e-mail.
 */
@Component
class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AdminProperties admin;

    AdminSeeder(AppUserRepository users, PasswordEncoder passwordEncoder, AdminProperties admin) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.admin = admin;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.count() > 0) {
            return;
        }
        String email = AppUser.normalizeEmail(admin.email());
        String password = admin.password();

        // Falha no boot em vez de subir um app em que ninguém consegue entrar.
        if (email == null || email.isBlank() || !email.contains("@")) {
            throw new IllegalStateException(
                    "Nenhum usuário cadastrado e ADMIN_EMAIL ausente ou inválido no .env.");
        }
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("Nenhum usuário cadastrado e ADMIN_PASSWORD ausente no .env.");
        }
        if (!PasswordPolicy.fitsBcrypt(password)) {
            throw new IllegalStateException(
                    "ADMIN_PASSWORD passa de " + PasswordPolicy.MAX_BYTES + " bytes (limite do BCrypt).");
        }

        users.save(new AppUser(email, passwordEncoder.encode(password), Role.ADMIN));
        log.warn("Usuário admin criado a partir do .env. Troque a senha em Configurações no primeiro acesso.");
    }
}
