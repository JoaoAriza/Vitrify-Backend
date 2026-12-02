package com.joao.vitrify.outreach.template;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.outreach.template.MessageTemplateService.TemplateInput;
import com.joao.vitrify.settings.SettingsService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/message-templates")
class MessageTemplateController {

    record TemplateResponse(UUID id, String locale, TemplatePurpose purpose, String name, String body,
                            boolean isDefault, Instant updatedAt) {

        static TemplateResponse of(MessageTemplate t) {
            return new TemplateResponse(t.getId(), t.getLocale(), t.getPurpose(), t.getName(), t.getBody(),
                    t.isDefault(), t.getUpdatedAt());
        }
    }

    /* purpose nula = só as variáveis comuns */
    record PreviewRequest(String body, UUID clientId, TemplatePurpose purpose) {
    }

    /** text = a mensagem como sairia; unknownVariables = o que impediria salvar. */
    record PreviewResponse(String text, List<String> unknownVariables, List<String> variables) {
    }

    private final MessageTemplateService templates;
    private final MessageComposer composer;
    private final SettingsService settings;
    private final ClientRepository clients;

    MessageTemplateController(MessageTemplateService templates, MessageComposer composer, SettingsService settings,
                              ClientRepository clients) {
        this.templates = templates;
        this.composer = composer;
        this.settings = settings;
        this.clients = clients;
    }

    @GetMapping
    List<TemplateResponse> list() {
        return templates.list().stream().map(TemplateResponse::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    TemplateResponse create(@RequestBody TemplateInput input) {
        return TemplateResponse.of(templates.create(input));
    }

    @PutMapping("/{id}")
    TemplateResponse update(@PathVariable UUID id, @RequestBody TemplateInput input) {
        return TemplateResponse.of(templates.update(id, input));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        templates.delete(id);
    }

    /** Prévia ao vivo do editor (HANDOFF §4.5: "editor com preview em Configurações"). */
    @PostMapping("/preview")
    PreviewResponse preview(@RequestBody PreviewRequest request) {
        String body = request.body() == null ? "" : request.body();
        Client client = request.clientId() == null ? null : clients.findById(request.clientId()).orElse(null);
        return new PreviewResponse(composer.preview(body, client, settings.get()),
                MessageRenderer.unknownVariables(body, request.purpose()),
                MessageRenderer.variablesFor(request.purpose()));
    }
}
