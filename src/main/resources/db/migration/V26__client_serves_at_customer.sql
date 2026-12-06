-- "Atende no endereço do cliente": eletricista, encanador e afins vão até o cliente e não recebem ninguém
-- no local. A vitrine troca o "venha nos visitar" por "vamos até você" e esconde estacionamento,
-- acessibilidade e ambiente, que falam de um lugar que o cliente não visita.
alter table client add column serves_at_customer boolean not null default false;

-- Os já cadastrados desses ramos (o mesmo critério do ícone da vitrine: raio e gota). No cadastro dá
-- para desmarcar.
update client set serves_at_customer = true
where category ilike any (array['%eletric%', '%elétric%', '%electric%', '%encanad%', '%plumb%',
                                '%hidraul%', '%hidrául%']);
