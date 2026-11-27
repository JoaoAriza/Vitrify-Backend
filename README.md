# Vitrify — Backend

API do Vitrify, um dashboard pessoal de prospecção: busca negócios locais no Google Places,
gera sites vitrine para cada um e prepara o primeiro contato pelo WhatsApp (modo assistido,
com trava de limite). Roda **só em localhost**, para uso individual.
Especificação completa: [HANDOFF.md](HANDOFF.md). Interface:
[Vitrify-frontend](https://github.com/JoaoAriza/Vitrify-frontend).

## Stack

Java 21 · Spring Boot 4.2 (Spring Framework 7, Jackson 3) · Spring Data JPA · Flyway ·
PostgreSQL 16 (Docker) · JUnit 5 + Testcontainers.

## Pré-requisitos

- JDK 21, Maven 3.9+
- Docker Desktop
- gitleaks (o hook de pre-commit exige): `winget install Gitleaks.Gitleaks`

## Primeira vez

```powershell
Copy-Item .env.example .env              # preencha; o .env nunca vai para o git
git config core.hooksPath .githooks      # pre-commit: gitleaks + bloqueio de .env/storage
```

## Rodando

```powershell
docker compose up -d       # Postgres em 127.0.0.1:5435 (lê o .env)
mvn spring-boot:run        # API em 127.0.0.1:8081 (aplica as migrações do Flyway)
```

Health: <http://127.0.0.1:8081/actuator/health>.

## Testes

```powershell
mvn test    # sobe um Postgres descartável via Testcontainers (Docker precisa estar ligado)
```

## Portas

| Serviço | Endereço |
|---|---|
| Backend | `127.0.0.1:8081` |
| Postgres | `127.0.0.1:5435` |

Tudo com bind explícito em `127.0.0.1` — nada fica exposto na rede local.

## Estrutura

```
src/main/java/com/joao/vitrify/   módulos por feature (auth, search, client, showcase,
                                  outreach, outcome, report, settings, shared)
src/main/resources/db/migration/  Flyway: V1 esquema, V2 países, V3 templates de mensagem
docker-compose.yml                Postgres 16
.githooks/pre-commit              gitleaks + bloqueio de .env/storage
```

Arquivos gerados pelo app (uploads, PNGs, ZIPs, vídeos) ficam em `../storage`, fora do git.

## Fases (HANDOFF §10)

| Fase | Entrega | Status |
|---|---|---|
| 0 | Setup: docker-compose, Boot 4 + Flyway, frontend com proxy | ✅ |
| 1 | Auth (sessão + CSRF, BCrypt, rate limit no login) | ⏳ |
| 2 | Cadastro manual + foto + tema | ⏳ |
| 3 | Vitrines (3 modelos, preview, PNG, ZIP) | ⏳ |
| 3b | Vídeo da vitrine (Playwright + FFmpeg) | ⏳ |
| 4 | Contato manual: telefone, idioma, templates, wa.me | ⏳ |
| 4b | Fila do dia com trava de limite | ⏳ |
| 5 | Busca Google Places + trava de cota | ⏳ |
| 6 | Histórico, resultado e job "sem resposta" | ⏳ |
| 7 | Relatórios + dashboard + CSV | ⏳ |
| 8 | Busca com grade (quadtree) | ⏳ |
| 9 | `vitrify-qa` (REST Assured + Playwright E2E) | ⏳ |
