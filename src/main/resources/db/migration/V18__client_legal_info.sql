-- Informações legais que o rodapé da vitrine mostra: razão social, CNPJ/NIF/VAT, registro.
-- Opcional; em vários países da Europa o site de uma empresa precisa dizer isso.
alter table client add column legal_info varchar(300);
