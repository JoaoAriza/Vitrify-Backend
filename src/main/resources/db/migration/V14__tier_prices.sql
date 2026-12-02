-- V14 — preço de cada nível de site por país (tabela_precos_prospeccao_sites.xlsx, dez/2026).
--
-- Níveis: 1 site vitrine · 2 pedidos de orçamento · 3 agenda e painel · 4 catálogo, pedidos e
-- pagamento · 5 sob medida. O que cada um inclui fica em proposal/i18n/proposal_*.properties.
--
-- Valores na moeda em que se cobra no país (na Argentina, dólar), editáveis em Configurações.
-- Faixa mínimo–máximo: criação (pagamento único) e mensalidade (hospedagem e manutenção).
-- País sem linha aqui (Espanha não está na planilha): a proposta pede os valores na hora.

create table tier_price (
    country_code char(2)        not null,
    tier         smallint       not null check (tier between 1 and 5),
    currency     char(3)        not null,
    setup_min    numeric(12, 2) not null check (setup_min >= 0),
    setup_max    numeric(12, 2) not null,
    monthly_min  numeric(12, 2) not null check (monthly_min >= 0),
    monthly_max  numeric(12, 2) not null,
    updated_at   timestamptz    not null default now(),
    primary key (country_code, tier),
    check (setup_max >= setup_min),
    check (monthly_max >= monthly_min)
);

insert into tier_price (country_code, tier, currency, setup_min, setup_max, monthly_min, monthly_max) values
    -- Reino Unido
    ('GB', 1, 'GBP', 249, 399, 29, 49),
    ('GB', 2, 'GBP', 498, 798, 46, 78),
    ('GB', 3, 'GBP', 797, 1277, 64, 108),
    ('GB', 4, 'GBP', 1245, 1995, 87, 147),
    ('GB', 5, 'GBP', 1992, 3192, 130, 220),
    -- Irlanda
    ('IE', 1, 'EUR', 249, 399, 29, 49),
    ('IE', 2, 'EUR', 498, 798, 46, 78),
    ('IE', 3, 'EUR', 797, 1277, 64, 108),
    ('IE', 4, 'EUR', 1245, 1995, 87, 147),
    ('IE', 5, 'EUR', 1992, 3192, 130, 220),
    -- Austrália
    ('AU', 1, 'AUD', 390, 590, 49, 69),
    ('AU', 2, 'AUD', 780, 1180, 78, 110),
    ('AU', 3, 'AUD', 1248, 1888, 108, 152),
    ('AU', 4, 'AUD', 1950, 2950, 147, 207),
    ('AU', 5, 'AUD', 3120, 4720, 220, 310),
    -- Nova Zelândia
    ('NZ', 1, 'NZD', 420, 650, 55, 75),
    ('NZ', 2, 'NZD', 840, 1300, 88, 120),
    ('NZ', 3, 'NZD', 1344, 2080, 121, 165),
    ('NZ', 4, 'NZD', 2100, 3250, 165, 225),
    ('NZ', 5, 'NZD', 3360, 5200, 248, 338),
    -- Portugal
    ('PT', 1, 'EUR', 199, 299, 25, 39),
    ('PT', 2, 'EUR', 398, 598, 40, 62),
    ('PT', 3, 'EUR', 637, 957, 55, 86),
    ('PT', 4, 'EUR', 995, 1495, 75, 117),
    ('PT', 5, 'EUR', 1592, 2392, 112, 176),
    -- Estados Unidos
    ('US', 1, 'USD', 350, 590, 39, 69),
    ('US', 2, 'USD', 700, 1180, 62, 110),
    ('US', 3, 'USD', 1120, 1888, 86, 152),
    ('US', 4, 'USD', 1750, 2950, 117, 207),
    ('US', 5, 'USD', 2800, 4720, 176, 310),
    -- Canadá
    ('CA', 1, 'CAD', 450, 750, 49, 79),
    ('CA', 2, 'CAD', 900, 1500, 78, 126),
    ('CA', 3, 'CAD', 1440, 2400, 108, 174),
    ('CA', 4, 'CAD', 2250, 3750, 147, 237),
    ('CA', 5, 'CAD', 3600, 6000, 220, 356),
    -- Alemanha
    ('DE', 1, 'EUR', 350, 550, 39, 65),
    ('DE', 2, 'EUR', 700, 1100, 62, 104),
    ('DE', 3, 'EUR', 1120, 1760, 86, 143),
    ('DE', 4, 'EUR', 1750, 2750, 117, 195),
    ('DE', 5, 'EUR', 2800, 4400, 176, 292),
    -- França
    ('FR', 1, 'EUR', 299, 499, 35, 59),
    ('FR', 2, 'EUR', 598, 998, 56, 94),
    ('FR', 3, 'EUR', 957, 1597, 77, 130),
    ('FR', 4, 'EUR', 1495, 2495, 105, 177),
    ('FR', 5, 'EUR', 2392, 3992, 158, 266),
    -- Itália
    ('IT', 1, 'EUR', 249, 449, 29, 49),
    ('IT', 2, 'EUR', 498, 898, 46, 78),
    ('IT', 3, 'EUR', 797, 1437, 64, 108),
    ('IT', 4, 'EUR', 1245, 2245, 87, 147),
    ('IT', 5, 'EUR', 1992, 3592, 130, 220),
    -- Polônia
    ('PL', 1, 'PLN', 990, 1690, 120, 190),
    ('PL', 2, 'PLN', 1980, 3380, 190, 300),
    ('PL', 3, 'PLN', 3170, 5410, 260, 420),
    ('PL', 4, 'PLN', 4950, 8450, 360, 570),
    ('PL', 5, 'PLN', 7920, 13520, 540, 860),
    -- Brasil
    ('BR', 1, 'BRL', 497, 797, 69, 99),
    ('BR', 2, 'BRL', 994, 1594, 110, 158),
    ('BR', 3, 'BRL', 1590, 2550, 152, 218),
    ('BR', 4, 'BRL', 2485, 3985, 207, 297),
    ('BR', 5, 'BRL', 3976, 6376, 310, 446),
    -- México
    ('MX', 1, 'MXN', 2490, 3990, 350, 490),
    ('MX', 2, 'MXN', 4980, 7980, 560, 780),
    ('MX', 3, 'MXN', 7970, 12770, 770, 1080),
    ('MX', 4, 'MXN', 12450, 19950, 1050, 1470),
    ('MX', 5, 'MXN', 19920, 31920, 1580, 2200),
    -- Chile
    ('CL', 1, 'CLP', 180000, 290000, 25000, 39000),
    ('CL', 2, 'CLP', 360000, 580000, 40000, 62000),
    ('CL', 3, 'CLP', 576000, 928000, 55000, 86000),
    ('CL', 4, 'CLP', 900000, 1450000, 75000, 117000),
    ('CL', 5, 'CLP', 1440000, 2320000, 112000, 176000),
    -- Colômbia
    ('CO', 1, 'COP', 690000, 1100000, 95000, 150000),
    ('CO', 2, 'COP', 1380000, 2200000, 152000, 240000),
    ('CO', 3, 'COP', 2208000, 3520000, 209000, 330000),
    ('CO', 4, 'COP', 3450000, 5500000, 285000, 450000),
    ('CO', 5, 'COP', 5520000, 8800000, 428000, 675000),
    -- Argentina
    ('AR', 1, 'USD', 150, 250, 20, 35),
    ('AR', 2, 'USD', 300, 500, 32, 56),
    ('AR', 3, 'USD', 480, 800, 44, 77),
    ('AR', 4, 'USD', 750, 1250, 60, 105),
    ('AR', 5, 'USD', 1200, 2000, 90, 158);
