package com.joao.vitrify.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Corpos de requisição e resposta do {@link AuthController}. */
final class AuthDtos {

    private AuthDtos() {
    }

    record LoginRequest(
            @NotBlank(message = "Informe o e-mail.") @Size(max = 254) String email,
            @NotBlank(message = "Informe a senha.") @Size(max = 200) String password) {

        /** Sem a senha: o toString padrão do record a incluiria, e toString acaba em log. */
        @Override
        public String toString() {
            return "LoginRequest[email=<oculto>, password=<oculta>]";
        }
    }

    record ChangePasswordRequest(
            @NotBlank(message = "Informe a senha atual.") @Size(max = 200) String currentPassword,
            @NotBlank(message = "Informe a nova senha.") @Size(max = 200) String newPassword) {

        @Override
        public String toString() {
            return "ChangePasswordRequest[<oculto>]";
        }
    }

    /** passwordChanged = false enquanto for a senha do seed (o dashboard mostra o aviso). */
    record MeResponse(String email, Role role, boolean passwordChanged) {

        static MeResponse of(AppUser user) {
            return new MeResponse(user.getEmail(), user.getRole(), user.getPasswordChangedAt() != null);
        }
    }
}
