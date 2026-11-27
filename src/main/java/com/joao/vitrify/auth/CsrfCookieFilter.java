package com.joao.vitrify.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Garante o cookie XSRF-TOKEN em toda resposta.
 *
 * <p>O token do Spring Security é "adiado": o cookie só é gravado quando alguém lê o token.
 * Numa SPA ninguém lê no servidor, então o primeiro POST (o próprio login) chegaria sem o
 * cookie e tomaria 403. Ler o token aqui força a gravação. O {@code csrf.spa()} do
 * Spring Security 7 configura o repositório e o handler, mas não faz esta parte.
 *
 * <p>Não é @Component de propósito: o Boot registraria também como filtro do servlet.
 */
class CsrfCookieFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) {
            token.getToken();
        }
        chain.doFilter(request, response);
    }
}
