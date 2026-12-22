package com.joao.vitrify.outcome;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tela "Respostas":
 * GET  /api/answers           — quem ainda pode responder e o que foi registrado nas últimas 24 h
 * POST /api/answers/{id}/undo — desfaz um "respondeu" ou um resultado (o último do cliente, até 24 h)
 */
@RestController
class AnswerController {

    private final AnswerService answers;

    AnswerController(AnswerService answers) {
        this.answers = answers;
    }

    @GetMapping("/api/answers")
    AnswerService.Answers list() {
        return answers.list();
    }

    @PostMapping("/api/answers/{id}/undo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void undo(@PathVariable UUID id) {
        answers.undo(id);
    }
}
