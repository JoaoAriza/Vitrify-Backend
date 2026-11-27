package com.joao.vitrify.auth;

import com.joao.vitrify.auth.AuthDtos.ChangePasswordRequest;
import com.joao.vitrify.auth.AuthDtos.LoginRequest;
import com.joao.vitrify.auth.AuthDtos.MeResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /login | GET /me | PUT /password. O logout (POST /api/auth/logout) é do próprio
 * Spring Security, configurado no {@link SecurityConfig}.
 */
@RestController
@RequestMapping("/api/auth")
class AuthController {

    private final AuthenticationManager authenticationManager;
    private final SessionAuthenticationStrategy loginSessionStrategy;
    private final SecurityContextRepository securityContextRepository;
    private final LoginRateLimiter rateLimiter;
    private final AuthService authService;
    private final SecurityContextHolderStrategy contextHolder = SecurityContextHolder.getContextHolderStrategy();

    AuthController(
            AuthenticationManager authenticationManager,
            SessionAuthenticationStrategy loginSessionStrategy,
            SecurityContextRepository securityContextRepository,
            LoginRateLimiter rateLimiter,
            AuthService authService) {
        this.authenticationManager = authenticationManager;
        this.loginSessionStrategy = loginSessionStrategy;
        this.securityContextRepository = securityContextRepository;
        this.rateLimiter = rateLimiter;
        this.authService = authService;
    }

    @PostMapping("/login")
    MeResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        // Antes de conferir a senha: a 6ª tentativa do minuto nem chega no BCrypt.
        rateLimiter.consume(request.getRemoteAddr());

        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(
                        AppUser.normalizeEmail(body.email()), body.password()));

        // Novo id de sessão + novo token CSRF (o formLogin faria isso sozinho; aqui é manual).
        loginSessionStrategy.onAuthentication(authentication, request, response);

        SecurityContext context = contextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        contextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        // O token CSRF novo também é "adiado"; ler aqui grava o cookie nesta resposta.
        if (request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) {
            token.getToken();
        }

        return authService.recordLogin(authentication.getName());
    }

    @GetMapping("/me")
    MeResponse me(Authentication authentication) {
        return authService.me(authentication.getName());
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(
            @Valid @RequestBody ChangePasswordRequest body, Authentication authentication, HttpServletRequest request) {
        authService.changePassword(authentication.getName(), body.currentPassword(), body.newPassword());
        // Credencial mudou: troca o id da sessão por garantia.
        request.changeSessionId();
    }
}
