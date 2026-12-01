-- Resultados que o Google devolveu mas são de outra cidade (o Text Search casa o texto também
-- com nome e rua: "Padaria Chapecó" na Rua Chapecó de Mandaguaçu). Ficam de fora da lista;
-- a busca guarda só quantos foram, para a tela avisar.
alter table search
    add column outside_city integer not null default 0 check (outside_city >= 0);
