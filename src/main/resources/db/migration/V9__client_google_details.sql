-- O que o Google sabe do lugar, trazido na importação (1 consulta de detalhes por cliente):
-- as comodidades da aba "Sobre" (editáveis no cadastro) e a nota com o número de avaliações
-- (só leitura; a vitrine mostra se show_google_rating, com "no Google" e o link do Maps).
alter table client
    add column amenities jsonb not null default '[]'::jsonb,
    add column google_rating numeric(2, 1) check (google_rating >= 1 and google_rating <= 5),
    add column google_rating_count integer check (google_rating_count >= 0),
    add column google_maps_uri varchar(2048),
    add column show_google_rating boolean not null default false;
