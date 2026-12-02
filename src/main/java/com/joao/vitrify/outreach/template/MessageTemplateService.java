package com.joao.vitrify.outreach.template;

import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.i18n.SupportedLocales;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Templates de mensagem (HANDOFF §4.5 e §4.8). Cada idioma tem no máximo um padrão por
 * finalidade, e o padrão nunca some: para trocar, marca-se outro como padrão.
 */
@Service
public class MessageTemplateService {

    public record TemplateInput(String locale, TemplatePurpose purpose, String name, String body, boolean isDefault) {
    }

    private final MessageTemplateRepository templates;

    MessageTemplateService(MessageTemplateRepository templates) {
        this.templates = templates;
    }

    @Transactional(readOnly = true)
    public List<MessageTemplate> list() {
        return templates.findAllByOrderByLocaleAscPurposeAscNameAsc();
    }

    @Transactional(readOnly = true)
    public MessageTemplate get(UUID id) {
        return templates.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Template não encontrado."));
    }

    /** O padrão do idioma e da finalidade, se existir. */
    @Transactional(readOnly = true)
    public Optional<MessageTemplate> defaultFor(String locale, TemplatePurpose purpose) {
        return templates.findByLocaleAndPurposeAndIsDefaultTrue(locale, purpose);
    }

    @Transactional
    public MessageTemplate create(TemplateInput input) {
        validate(input);
        MessageTemplate template = templates.saveAndFlush(
                new MessageTemplate(input.locale(), input.purpose(), input.name().trim(), input.body().strip(), false));
        // Padrão: primeiro tira dos outros, depois marca este (índice único parcial no banco).
        boolean firstOfItsKind = defaultFor(input.locale(), input.purpose()).isEmpty();
        if (input.isDefault() || firstOfItsKind) {
            makeDefault(template);
        }
        return get(template.getId()); // o makeDefault limpa o contexto: relê o estado do banco
    }

    @Transactional
    public MessageTemplate update(UUID id, TemplateInput input) {
        validate(input);
        MessageTemplate template = get(id);
        boolean wasDefault = template.isDefault();
        boolean movesAway = !template.getLocale().equals(input.locale()) || template.getPurpose() != input.purpose();
        if (wasDefault && (!input.isDefault() || movesAway)) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Este é o template padrão. Marque outro como padrão antes de desmarcar ou mudar o idioma deste.");
        }
        template.edit(input.locale(), input.purpose(), input.name().trim(), input.body().strip());
        templates.saveAndFlush(template);
        if (input.isDefault() && !wasDefault) {
            makeDefault(template);
        }
        return get(id);
    }

    @Transactional
    public void delete(UUID id) {
        MessageTemplate template = get(id);
        if (template.isDefault()) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Não dá para excluir o template padrão. Marque outro como padrão primeiro.");
        }
        // contact_attempt.template_id é ON DELETE SET NULL: o histórico guarda o texto enviado.
        templates.delete(template);
    }

    private void makeDefault(MessageTemplate template) {
        templates.clearDefault(template.getLocale(), template.getPurpose(), template.getId());
        MessageTemplate fresh = get(template.getId());
        fresh.setDefault(true);
        templates.saveAndFlush(fresh);
    }

    private static void validate(TemplateInput input) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (!SupportedLocales.isSupported(input.locale())) {
            errors.put("locale", "Idioma não suportado.");
        }
        if (input.purpose() == null) {
            errors.put("purpose", "Escolha a finalidade.");
        }
        if (input.name() == null || input.name().isBlank()) {
            errors.put("name", "Informe um nome.");
        } else if (input.name().length() > 120) {
            errors.put("name", "No máximo 120 caracteres.");
        }
        if (input.body() == null || input.body().isBlank()) {
            errors.put("body", "Escreva a mensagem.");
        } else if (input.body().length() > 2000) {
            errors.put("body", "No máximo 2000 caracteres.");
        } else {
            List<String> unknown = MessageRenderer.unknownVariables(input.body(), input.purpose());
            if (!unknown.isEmpty()) {
                errors.put("body", "Variável desconhecida: "
                        + unknown.stream().map(v -> "{{" + v + "}}").collect(Collectors.joining(", "))
                        + ". Use " + MessageRenderer.variablesFor(input.purpose()).stream().map(v -> "{{" + v + "}}")
                        .collect(Collectors.joining(", ")) + ".");
            }
        }
        if (!errors.isEmpty()) {
            throw ApiException.invalidFields(errors);
        }
    }
}
