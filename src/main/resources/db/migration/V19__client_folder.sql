-- A pasta do cliente no storage passa a ter o nome dele: showcases/{folder}, videos/{folder} e
-- uploads/{folder}, com folder = "delicias-da-mari-279d27". Até aqui era o id, ilegível no Explorer.
-- Quem já existe continua com o id; o app move os arquivos e troca o nome ao subir (ClientFolders),
-- porque SQL não move arquivo.
alter table client add column folder varchar(60);
update client set folder = id::text;
alter table client alter column folder set not null;
alter table client alter column folder set default gen_random_uuid()::text;
alter table client add constraint uq_client_folder unique (folder);
