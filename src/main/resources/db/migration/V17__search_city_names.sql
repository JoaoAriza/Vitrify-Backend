-- A cidade com outro nome no Google: "Turim" é "Torino", e no Reino Unido a cidade vem no
-- campo postal_town. A busca guarda de quais cidades eram os resultados que ficaram de fora
-- (nome → quantos), para a tela dizer quais em vez de só "0 resultados".
alter table search
    add column outside_cities jsonb not null default '{}'::jsonb;

-- Os nomes que o Geocoding dá à cidade, junto com os limites dela (os mesmos 30 dias).
alter table geocode_cache
    add column city_names jsonb not null default '[]'::jsonb;
