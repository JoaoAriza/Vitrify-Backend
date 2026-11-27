-- V1 — esquema inicial do Vitrify (HANDOFF §5).
--
-- Convenções:
--   * PK uuid gerada pelo banco (gen_random_uuid, nativo desde o PG 13);
--     exceções: app_settings (linha única id=1), country_locale (ISO) e known_place (place_id).
--   * Datas sempre timestamptz (UTC no banco; o fuso de exibição é decisão do app).
--   * Enums como varchar + CHECK: o banco recusa valor fora da lista mesmo vindo de SQL direto.
--   * Dados do cliente são apagados em cascata com o cadastro (LGPD: apagar descartados).

-- ─────────────────────────────────────────────────────────────────────────
-- Usuário e configurações
-- ─────────────────────────────────────────────────────────────────────────

create table app_user (
    id                  uuid primary key default gen_random_uuid(),
    email               varchar(254) not null,
    password_hash       varchar(100) not null,
    role                varchar(20)  not null default 'ADMIN' check (role in ('ADMIN')),
    -- nulo = ainda é a senha do seed → o dashboard mostra o aviso de senha fraca
    password_changed_at timestamptz,
    created_at          timestamptz  not null default now(),
    last_login_at       timestamptz
);
create unique index ux_app_user_email on app_user (lower(email));

create table app_settings (
    id                            smallint primary key default 1 check (id = 1),
    sender_name                   varchar(120),
    sender_company                varchar(120),
    signature                     text,
    no_response_days              integer     not null default 7    check (no_response_days between 1 and 90),
    fallback_locale               varchar(10) not null default 'en',
    maps_monthly_limit_enterprise integer     not null default 900  check (maps_monthly_limit_enterprise >= 0),
    maps_monthly_limit_essentials integer     not null default 9000 check (maps_monthly_limit_essentials >= 0),
    -- teto de 50 também no banco; o teto "de verdade" é a constante no código (HANDOFF §4.9)
    daily_send_cap                integer     not null default 20   check (daily_send_cap between 1 and 50),
    min_send_interval_s           integer     not null default 180  check (min_send_interval_s >= 0),
    -- janela padrão do cliente, no fuso DELE
    client_window                 jsonb       not null default
        '{"days":["MON","TUE","WED","THU","FRI"],"slots":[{"start":"09:00","end":"11:30"},{"start":"14:00","end":"17:30"}]}',
    -- minha disponibilidade, no MEU fuso (também define a "data do dia" da fila)
    owner_availability            jsonb       not null default
        '{"timeZone":"America/Sao_Paulo","days":["MON","TUE","WED","THU","FRI"],"slots":[{"start":"08:00","end":"19:00"}]}',
    queue_generation_time         time        not null default '07:00',
    diversity_max_pct             integer     not null default 50   check (diversity_max_pct between 1 and 100),
    brake_refusal_pct             integer     not null default 30   check (brake_refusal_pct between 1 and 100),
    brake_block_count             integer     not null default 2    check (brake_block_count >= 1),
    updated_at                    timestamptz not null default now()
);
insert into app_settings (id) values (1);

-- country_code → idioma/moeda/fuso padrão. Seed em V2.
create table country_locale (
    country_code      char(2)     primary key,
    default_locale    varchar(10) not null,
    alt_locales       text[]      not null default '{}',
    currency          char(3)     not null,
    -- fuso principal do país; single_time_zone = o país tem um fuso só e o padrão basta (§4.9)
    default_time_zone varchar(64) not null,
    single_time_zone  boolean     not null
);

-- ─────────────────────────────────────────────────────────────────────────
-- Busca no Google Places
-- ─────────────────────────────────────────────────────────────────────────

create table search (
    id             uuid primary key default gen_random_uuid(),
    country_code   char(2)      not null,
    region         varchar(120),
    city           varchar(120) not null,
    district       varchar(120),
    category_label varchar(120) not null,
    places_type    varchar(80),
    text_query     varchar(500) not null,
    filters        jsonb        not null default '{}',
    status         varchar(10)  not null default 'RUNNING' check (status in ('RUNNING', 'DONE', 'FAILED')),
    requests_used  integer      not null default 0,
    results_count  integer      not null default 0,
    error          text,
    created_at     timestamptz  not null default now(),
    finished_at    timestamptz
);
create index ix_search_created_at on search (created_at desc);

-- ─────────────────────────────────────────────────────────────────────────
-- Cliente
-- ─────────────────────────────────────────────────────────────────────────

create table client (
    id                 uuid primary key default gen_random_uuid(),
    source             varchar(10)  not null check (source in ('MAPS', 'MANUAL')),
    place_id           varchar(255),
    search_id          uuid references search (id) on delete set null,
    business_name      varchar(200) not null,
    category           varchar(120) not null,
    country_code       char(2)      not null,
    region             varchar(120),
    city               varchar(120) not null,
    address            varchar(500),
    phone_e164         varchar(20)  not null,
    -- tipo devolvido pelo libphonenumber (MOBILE, FIXED_LINE, FIXED_LINE_OR_MOBILE…)
    phone_type         varchar(30),
    whatsapp_enabled   boolean      not null default false,
    email              varchar(254),
    website            varchar(2048),
    instagram          varchar(300),
    facebook           varchar(300),
    tagline            varchar(200),
    about              text,
    services           jsonb        not null default '[]',
    opening_hours      jsonb,
    locale             varchar(10)  not null,
    theme              jsonb        not null,
    preferred_template varchar(20)  check (preferred_template in ('classico', 'moderno', 'minimal')),
    photo_path         varchar(500),
    time_zone          varchar(64),
    notes              text,
    status             varchar(20)  not null default 'NOVO' check (status in (
                           'NOVO', 'VITRINE_GERADA', 'NA_FILA', 'ENVIADO', 'RESPONDEU',
                           'AMOSTRA_ACEITA', 'VIDEO_ENVIADO', 'FECHADO', 'RECUSOU', 'SEM_RESPOSTA')),
    created_at         timestamptz  not null default now(),
    updated_at         timestamptz  not null default now()
);
create index ix_client_status on client (status);
create index ix_client_country_category on client (country_code, category);
create index ix_client_phone on client (phone_e164);
create index ix_client_place on client (place_id) where place_id is not null;

create table search_result (
    id                  uuid primary key default gen_random_uuid(),
    search_id           uuid         not null references search (id) on delete cascade,
    place_id            varchar(255) not null,
    display_name        varchar(300) not null,
    formatted_address   varchar(500),
    phone_international varchar(40),
    website_uri         varchar(2048),
    website_kind        varchar(10)  not null check (website_kind in ('NONE', 'SOCIAL', 'SITE')),
    primary_type        varchar(80),
    rating              numeric(2, 1),
    rating_count        integer,
    business_status     varchar(40),
    google_maps_uri     varchar(2048),
    score               smallint     not null default 0 check (score between 0 and 100),
    imported_client_id  uuid references client (id) on delete set null,
    discarded           boolean      not null default false,
    fetched_at          timestamptz  not null default now(),
    -- retenção de 30 dias para não importados (termos do Google, §9)
    expires_at          timestamptz  not null,
    unique (search_id, place_id)
);
create index ix_search_result_place on search_result (place_id);
create index ix_search_result_expires on search_result (expires_at) where imported_client_id is null;

-- Só place_id + status: o único dado que os termos permitem guardar indefinidamente.
create table known_place (
    place_id       varchar(255) primary key,
    first_seen_at  timestamptz not null default now(),
    last_status    varchar(30) not null,
    last_status_at timestamptz not null default now(),
    client_id      uuid references client (id) on delete set null
);

-- ─────────────────────────────────────────────────────────────────────────
-- Vitrine (inclui o vídeo do modelo preferido, §4.4.1)
-- ─────────────────────────────────────────────────────────────────────────

create table showcase (
    id                uuid primary key default gen_random_uuid(),
    client_id         uuid        not null references client (id) on delete cascade,
    template_code     varchar(20) not null check (template_code in ('classico', 'moderno', 'minimal')),
    version           integer     not null check (version >= 1),
    slug              varchar(80) not null unique,
    data_snapshot     jsonb       not null,
    html              text        not null,
    png_desktop_path  varchar(500),
    png_mobile_path   varchar(500),
    zip_path          varchar(500),
    created_at        timestamptz not null default now(),
    -- nulo nos modelos que não têm vídeo (só o preferido tem)
    video_status      varchar(10) check (video_status in ('PENDENTE', 'GERANDO', 'PRONTO', 'ERRO')),
    video_attempts    integer     not null default 0,
    video_error       text,
    video_master_path varchar(500),
    video_send_path   varchar(500),
    video_poster_path varchar(500),
    video_duration_ms integer,
    unique (client_id, template_code, version)
);
create index ix_showcase_client on showcase (client_id);
create index ix_showcase_video_status on showcase (video_status);

-- ─────────────────────────────────────────────────────────────────────────
-- Mensagens e contato
-- ─────────────────────────────────────────────────────────────────────────

create table message_template (
    id         uuid primary key default gen_random_uuid(),
    locale     varchar(10)  not null,
    -- AMOSTRA = primeiro contato (com a imagem); VIDEO = texto curto do envio do vídeo (§4.9)
    purpose    varchar(10)  not null default 'AMOSTRA' check (purpose in ('AMOSTRA', 'VIDEO')),
    name       varchar(120) not null,
    body       text         not null,
    is_default boolean      not null default false,
    created_at timestamptz  not null default now(),
    updated_at timestamptz  not null default now()
);
-- no máximo um padrão por idioma e finalidade
create unique index ux_message_template_default on message_template (locale, purpose) where is_default;

create table do_not_contact (
    id         uuid primary key default gen_random_uuid(),
    phone_e164 varchar(20),
    place_id   varchar(255),
    reason     varchar(300),
    created_at timestamptz not null default now(),
    check (phone_e164 is not null or place_id is not null)
);
create unique index ux_do_not_contact_phone on do_not_contact (phone_e164) where phone_e164 is not null;
create unique index ux_do_not_contact_place on do_not_contact (place_id) where place_id is not null;

-- ─────────────────────────────────────────────────────────────────────────
-- Fila do dia (§4.9)
-- ─────────────────────────────────────────────────────────────────────────

create table daily_queue (
    id           uuid primary key default gen_random_uuid(),
    -- data no MEU fuso (owner_availability.timeZone)
    queue_date   date        not null unique,
    cap_applied  integer     not null check (cap_applied between 0 and 50),
    brake_active boolean     not null default false,
    status       varchar(15) not null default 'GERADA'
                     check (status in ('GERADA', 'EM_ANDAMENTO', 'PAUSADA', 'FECHADA')),
    generated_at timestamptz not null default now(),
    started_at   timestamptz,
    closed_at    timestamptz
);

create table daily_queue_item (
    id               uuid primary key default gen_random_uuid(),
    queue_id         uuid        not null references daily_queue (id) on delete cascade,
    client_id        uuid        not null references client (id) on delete cascade,
    showcase_id      uuid        not null references showcase (id) on delete cascade,
    position         integer     not null,
    priority_score   integer     not null default 0,
    selection_reason varchar(12) not null check (selection_reason in ('ADIADO', 'SCORE', 'FIXADO', 'SUBSTITUTO')),
    status           varchar(10) not null default 'NA_FILA'
                         check (status in ('NA_FILA', 'LIBERADO', 'ENVIADO', 'PULADO', 'ADIADO')),
    postpone_count   integer     not null default 0 check (postpone_count >= 0),
    released_at      timestamptz,
    sent_at          timestamptz,
    skip_reason      varchar(300),
    unique (queue_id, client_id)
);
create index ix_daily_queue_item_queue_status on daily_queue_item (queue_id, status);

-- Todo envio gera um registro aqui; kind = AMOSTRA é o que conta no limite diário.
create table contact_attempt (
    id               uuid primary key default gen_random_uuid(),
    client_id        uuid        not null references client (id) on delete cascade,
    showcase_id      uuid references showcase (id) on delete set null,
    queue_item_id    uuid references daily_queue_item (id) on delete set null,
    kind             varchar(10) not null check (kind in ('AMOSTRA', 'VIDEO', 'TEXTO')),
    channel          varchar(20) not null default 'WHATSAPP',
    phone_e164       varchar(20) not null,
    locale           varchar(10) not null,
    template_id      uuid references message_template (id) on delete set null,
    message_rendered text        not null,
    sent_at          timestamptz not null default now(),
    undone           boolean     not null default false
);
create index ix_contact_attempt_sent_at on contact_attempt (sent_at);
create index ix_contact_attempt_kind_sent_at on contact_attempt (kind, sent_at);
create index ix_contact_attempt_client on contact_attempt (client_id);
create index ix_contact_attempt_phone on contact_attempt (phone_e164);

-- ─────────────────────────────────────────────────────────────────────────
-- Resultado (§4.6)
-- ─────────────────────────────────────────────────────────────────────────

create table outcome (
    id              uuid primary key default gen_random_uuid(),
    client_id       uuid        not null references client (id) on delete cascade,
    result          varchar(15) not null check (result in ('AMOSTRA_ACEITA', 'FECHADO', 'RECUSOU', 'SEM_RESPOSTA')),
    refusal_reason  varchar(25) check (refusal_reason in (
                        'JA_TEM_SITE', 'PRECO', 'SEM_INTERESSE', 'SEM_TEMPO_AGORA',
                        'NAO_E_O_DONO', 'BLOQUEOU_OU_DENUNCIOU', 'OUTRO')),
    refusal_note    text,
    deal_value      numeric(12, 2) check (deal_value >= 0),
    currency        char(3),
    chosen_template varchar(20) check (chosen_template in ('classico', 'moderno', 'minimal')),
    decided_at      timestamptz not null default now(),
    notes           text,
    -- motivo de recusa só faz sentido em RECUSOU
    check (result = 'RECUSOU' or refusal_reason is null)
);
create index ix_outcome_client on outcome (client_id);
create index ix_outcome_result_decided on outcome (result, decided_at);

-- ─────────────────────────────────────────────────────────────────────────
-- Uso da API do Google (trava de cota, §4.2)
-- ─────────────────────────────────────────────────────────────────────────

create table api_usage_log (
    id            uuid primary key default gen_random_uuid(),
    called_at     timestamptz not null default now(),
    api           varchar(40) not null,
    sku           varchar(40) not null,
    http_status   integer,
    -- set null: apagar uma busca não pode "devolver" cota já gasta
    search_id     uuid references search (id) on delete set null,
    results_count integer
);
create index ix_api_usage_log_called_at_sku on api_usage_log (called_at, sku);
