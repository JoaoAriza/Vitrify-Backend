-- V12 — mais mídia na vitrine, cada parte ligada por uma caixa no cadastro do cliente:
--   hero_media_enabled:     fundo do topo (foto ou vídeo) com o texto por cima, sobre uma película escura;
--   gallery_photos_enabled: galeria de fotos (até 8);
--   gallery_videos_enabled: vídeos na galeria (até 3).
-- Desligar a caixa não apaga nada: só tira a parte da próxima versão da vitrine.
--
-- Os arquivos ficam em storage/uploads/media/ — fotos re-encodadas em JPEG (sem EXIF/GPS) e
-- vídeos re-encodados pelo FFmpeg em H.264 sem som e sem metadados (o celular grava o GPS no
-- MP4), cada vídeo com um quadro de capa (poster). Os limites (1 fundo, 8 fotos, 3 vídeos)
-- ficam no código, que dá a mensagem certa.

alter table client
    add column hero_media_enabled boolean not null default false,
    add column gallery_photos_enabled boolean not null default false,
    add column gallery_videos_enabled boolean not null default false;

create table client_media (
    id          uuid primary key default gen_random_uuid(),
    client_id   uuid        not null references client (id) on delete cascade,
    slot        varchar(10) not null check (slot in ('HERO', 'GALLERY')),
    kind        varchar(10) not null check (kind in ('PHOTO', 'VIDEO')),
    file_path   varchar(300) not null,
    poster_path varchar(300),
    width       integer     not null check (width > 0),
    height      integer     not null check (height > 0),
    duration_ms integer check (duration_ms > 0),
    position    integer     not null default 0,
    created_at  timestamptz not null default now(),
    -- Vídeo tem capa e duração; foto não tem nenhum dos dois.
    constraint client_media_video_fields check (
        (kind = 'VIDEO' and poster_path is not null and duration_ms is not null)
        or (kind = 'PHOTO' and poster_path is null and duration_ms is null))
);

create index client_media_client_idx on client_media (client_id, slot, position);
-- Um fundo do topo por cliente (trocar = apagar o anterior na mesma transação).
create unique index client_media_one_hero on client_media (client_id) where slot = 'HERO';
