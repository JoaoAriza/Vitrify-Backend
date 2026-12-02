-- V15 — proposta de preço pelo WhatsApp: um nível, a criação e a mensalidade.
--
-- Sai pela conversa (não conta no limite diário), só depois que o cliente respondeu. O envio
-- guarda o que foi proposto, para o fechamento começar pelos mesmos valores.
--
-- Variáveis só deste template: {{pacote}} (nome do nível), {{itens}} (o que inclui) e
-- {{valores}} (criação e mensalidade), montadas no idioma e na moeda do cliente.
-- pl: sem verbo no passado e com o nome do estabelecimento fora da frase (nome não declina).

alter table contact_attempt drop constraint contact_attempt_kind_check;
alter table contact_attempt add constraint contact_attempt_kind_check
    check (kind in ('AMOSTRA', 'VIDEO', 'TEXTO', 'PROPOSTA'));

alter table contact_attempt
    add column proposal_tier     integer check (proposal_tier between 1 and 5),
    -- nulo = não cobra essa parte (só criação, ou só mensalidade)
    add column proposal_setup    numeric(12, 2) check (proposal_setup > 0),
    add column proposal_monthly  numeric(12, 2) check (proposal_monthly > 0),
    add column proposal_currency char(3),
    add constraint contact_attempt_proposal_check
        check ((kind = 'PROPOSTA') = (proposal_tier is not null));

alter table message_template drop constraint message_template_purpose_check;
alter table message_template add constraint message_template_purpose_check
    check (purpose in ('AMOSTRA', 'VIDEO', 'BENEFICIOS_AMOSTRA', 'BENEFICIOS_VIDEO', 'PROPOSTA'));

insert into message_template (locale, purpose, name, body, is_default) values
('pt-BR', 'PROPOSTA', 'Proposta', $$Segue a proposta para {{estabelecimento}}:

*{{pacote}}*
{{itens}}

{{valores}}

Se quiserem ajustar alguma coisa, é só me falar. Podemos seguir?$$, true),

('pt-PT', 'PROPOSTA', 'Proposta', $$Segue a proposta para {{estabelecimento}}:

*{{pacote}}*
{{itens}}

{{valores}}

Se quiserem ajustar alguma coisa, é só dizer. Podemos avançar?$$, true),

('es', 'PROPOSTA', 'Proposta', $$Les envío la propuesta para {{estabelecimento}}:

*{{pacote}}*
{{itens}}

{{valores}}

Si quieren ajustar algo, me avisan. ¿Seguimos?$$, true),

('en', 'PROPOSTA', 'Proposta', $$Here's the proposal for {{estabelecimento}}:

*{{pacote}}*
{{itens}}

{{valores}}

If you'd like to change anything, just let me know. Shall we go ahead?$$, true),

('fr', 'PROPOSTA', 'Proposta', $$Voici la proposition pour {{estabelecimento}} :

*{{pacote}}*
{{itens}}

{{valores}}

Si vous souhaitez ajuster quelque chose, dites-le-moi. On continue ?$$, true),

('de', 'PROPOSTA', 'Proposta', $$Hier ist mein Vorschlag für {{estabelecimento}}:

*{{pacote}}*
{{itens}}

{{valores}}

Wenn Sie etwas anpassen möchten, sagen Sie mir gern Bescheid. Soll ich weitermachen?$$, true),

('it', 'PROPOSTA', 'Proposta', $$Vi mando la proposta per {{estabelecimento}}:

*{{pacote}}*
{{itens}}

{{valores}}

Se volete modificare qualcosa, fatemi sapere. Procediamo?$$, true),

('pl', 'PROPOSTA', 'Proposta', $$Przesyłam propozycję — {{estabelecimento}}:

*{{pacote}}*
{{itens}}

{{valores}}

Jeśli chcą Państwo coś zmienić, proszę dać znać. Czy mogę zaczynać?$$, true);
