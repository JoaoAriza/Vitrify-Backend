package com.joao.vitrify.search;

import com.joao.vitrify.client.ClientService;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Verificação na web (site e redes de quem não os ligou à ficha do Maps):
 * POST /api/searches/{id}/web-check — verifica os que faltam, em segundo plano (o andamento vem em GET /api/searches/{id})
 * POST /api/search-results/{id}/web-link — "é dele" / "não é dele"
 * POST /api/clients/{id}/web-check — do cadastro: só mostra o que achou, quem preenche e salva sou eu
 */
@RestController
class WebCheckController {

    record DecisionRequest(WebChecks.Kind kind, Boolean mine) {
    }

    private final WebChecker checker;
    private final SearchService searches;
    private final ClientService clients;

    WebCheckController(WebChecker checker, SearchService searches, ClientService clients) {
        this.checker = checker;
        this.searches = searches;
        this.clients = clients;
    }

    @PostMapping("/api/searches/{id}/web-check")
    @ResponseStatus(HttpStatus.ACCEPTED)
    SearchDtos.SearchView check(@PathVariable UUID id) {
        checker.request(id);
        return searches.get(id);
    }

    @PostMapping("/api/search-results/{id}/web-link")
    SearchDtos.ResultView decide(@PathVariable UUID id, @RequestBody DecisionRequest request) {
        return searches.decideWebLink(id, request.kind(), request.mine());
    }

    @PostMapping("/api/clients/{id}/web-check")
    WebChecker.ClientCheck checkClient(@PathVariable UUID id) {
        return checker.checkClient(clients.get(id));
    }
}
