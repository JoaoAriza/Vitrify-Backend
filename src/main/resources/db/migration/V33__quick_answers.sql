-- Tela "Respostas" (pedido de 22/12/2026): registrar o que o cliente respondeu com um clique.

-- Dois motivos que apareceram nas conversas de dezembro.
alter table outcome drop constraint outcome_refusal_reason_check;
alter table outcome add constraint outcome_refusal_reason_check check (refusal_reason in (
    'JA_TEM_SITE', 'PRECO', 'SEM_INTERESSE', 'RECEBE_MUITAS_OFERTAS', 'FAZ_COM_IA', 'SEM_TEMPO_AGORA',
    'NAO_E_O_DONO', 'BLOQUEOU_OU_DENUNCIOU', 'OUTRO'));

-- Um clique só pede "desfazer": quando foi registrado (a data da resposta pode ser de outro dia) e a
-- situação do cliente antes e depois. Vazio no que é automático e no que já existia: não se desfaz.
alter table outcome
    add column registered_at        timestamptz,
    add column status_before        varchar(20),
    add column status_after         varchar(20),
    -- este resultado pôs o cliente no "não contatar": desfazer tira
    add column added_do_not_contact boolean not null default false;

alter table client_event
    add column registered_at timestamptz,
    add column status_before varchar(20),
    add column status_after  varchar(20);
