package com.joao.vitrify.outcome;

import com.joao.vitrify.showcase.TemplateCode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Histórico e resultado (HANDOFF §4.6 e §6):
 * PUT  /api/clients/{id}/outcome   — amostra aceita / fechou / recusou (cada registro fica no histórico)
 * POST /api/clients/{id}/responded — "o cliente respondeu" {note?, respondedOn?}
 * POST /api/clients/{id}/notes     — nota livre {note}
 * GET  /api/clients/{id}/timeline  — tudo o que aconteceu, mais recente primeiro
 */
@RestController
class OutcomeController {

    record OutcomeResponse(UUID id, Outcome.Result result, Outcome.RefusalReason refusalReason, String refusalNote,
                           BigDecimal dealValue, String currency, Integer tier, BigDecimal monthlyValue,
                           TemplateCode chosenTemplate, Instant decidedAt, String notes) {

        static OutcomeResponse of(Outcome o) {
            return new OutcomeResponse(o.getId(), o.getResult(), o.getRefusalReason(), o.getRefusalNote(),
                    o.getDealValue(), o.getCurrency(), o.getTier(), o.getMonthlyValue(), o.getChosenTemplate(),
                    o.getDecidedAt(), o.getNotes());
        }
    }

    record NoteRequest(String note) {
    }

    record RespondedRequest(String note, LocalDate respondedOn) {
    }

    record EventResponse(UUID id, ClientEvent.Kind kind, String note, Instant at) {

        static EventResponse of(ClientEvent e) {
            return new EventResponse(e.getId(), e.getKind(), e.getNote(), e.getAt());
        }
    }

    private final OutcomeService outcomes;
    private final TimelineService timeline;

    OutcomeController(OutcomeService outcomes, TimelineService timeline) {
        this.outcomes = outcomes;
        this.timeline = timeline;
    }

    @PutMapping("/api/clients/{clientId}/outcome")
    OutcomeResponse register(@PathVariable UUID clientId, @RequestBody OutcomeService.OutcomeRequest request) {
        return OutcomeResponse.of(outcomes.register(clientId, request));
    }

    @PostMapping("/api/clients/{clientId}/responded")
    @ResponseStatus(HttpStatus.CREATED)
    EventResponse responded(@PathVariable UUID clientId, @RequestBody(required = false) RespondedRequest request) {
        return EventResponse.of(request == null ? outcomes.responded(clientId, null, null)
                : outcomes.responded(clientId, request.note(), request.respondedOn()));
    }

    @PostMapping("/api/clients/{clientId}/notes")
    @ResponseStatus(HttpStatus.CREATED)
    EventResponse note(@PathVariable UUID clientId, @RequestBody NoteRequest request) {
        return EventResponse.of(outcomes.note(clientId, request.note()));
    }

    @GetMapping("/api/clients/{clientId}/timeline")
    TimelineService.Timeline timeline(@PathVariable UUID clientId) {
        return timeline.of(clientId);
    }
}
