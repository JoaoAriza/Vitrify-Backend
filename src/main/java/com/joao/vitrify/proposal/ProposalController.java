package com.joao.vitrify.proposal;

import com.joao.vitrify.outreach.contact.ContactAttempt;
import com.joao.vitrify.outreach.contact.ContactKind;
import com.joao.vitrify.outreach.contact.ContactService;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Proposta de preço (fora do limite diário, só depois que o cliente respondeu):
 * GET  /api/clients/{id}/proposal         — níveis com o preço do país, o sugerido e o que impede
 * POST /api/clients/{id}/proposal/preview — o texto que sairia {tier, setup, monthly}
 * POST /api/clients/{id}/proposals        — registra e devolve o link da conversa; "desfazer" vale por 10 s
 */
@RestController
class ProposalController {

    /** Mesmo formato dos outros envios: a tela usa o mesmo aviso com "desfazer". */
    record SentProposal(UUID contactId, ContactKind kind, String url, String message, String locale, Instant sentAt,
                        Instant undoUntil) {
    }

    private final ProposalService proposals;

    ProposalController(ProposalService proposals) {
        this.proposals = proposals;
    }

    @GetMapping("/api/clients/{clientId}/proposal")
    ProposalService.Options options(@PathVariable UUID clientId) {
        return proposals.options(clientId);
    }

    @PostMapping("/api/clients/{clientId}/proposal/preview")
    ProposalService.Preview preview(@PathVariable UUID clientId,
                                    @RequestBody ProposalService.ProposalRequest request) {
        return proposals.preview(clientId, request);
    }

    @PostMapping("/api/clients/{clientId}/proposals")
    @ResponseStatus(HttpStatus.CREATED)
    SentProposal send(@PathVariable UUID clientId, @RequestBody ProposalService.ProposalRequest request) {
        ContactService.Sent sent = proposals.send(clientId, request);
        ContactAttempt a = sent.attempt();
        return new SentProposal(a.getId(), a.getKind(), sent.url(), a.getMessageRendered(), a.getLocale(),
                a.getSentAt(), sent.undoUntil());
    }
}
