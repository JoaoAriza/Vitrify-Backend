-- Depoimentos digitados no cadastro ("O que dizem os clientes"): [{text, author, rating}],
-- até 6, nota de 1 a 5. Nunca o texto das avaliações do Google (HANDOFF-ESTADO §8).
alter table client add column testimonials jsonb not null default '[]'::jsonb;
