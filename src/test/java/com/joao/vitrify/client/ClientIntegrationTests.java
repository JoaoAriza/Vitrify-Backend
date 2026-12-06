package com.joao.vitrify.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Fase 2 (HANDOFF §4.3): CRUD do cadastro manual, telefone, idioma, fuso, links e tema. */
class ClientIntegrationTests extends LoggedInIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeEach
    void cleanClients() {
        jdbc.update("delete from client");
    }

    /** Cadastro mínimo válido de Maringá; cada teste ajusta o que precisa. */
    static Map<String, Object> padaria() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("businessName", "Padaria da Vila");
        body.put("category", "Padaria");
        body.put("countryCode", "br");
        body.put("city", "Maringá");
        body.put("region", "PR");
        body.put("phone", "(44) 99999-8888");
        body.put("theme", new LinkedHashMap<>(Map.of(
                "primary", "#0F766E", "mode", "light", "fontPair", "moderna")));
        return body;
    }

    static String json(Object value) {
        return JSON.writeValueAsString(value);
    }

    private HttpResponse<String> create(Map<String, Object> body) {
        return api.post("/api/clients", json(body));
    }

    private static <T> T read(HttpResponse<String> response, String path) {
        return JsonPath.read(response.body(), path);
    }

    @Nested
    class Comodidades {

        @Test
        void comodidadesDoFormularioSemRepetirENaOrdemDaVitrine() {
            Map<String, Object> body = padaria();
            body.put("amenities", List.of("NFC", "DELIVERY", "DELIVERY", "TAKEOUT"));
            // Sem nota do Google não há o que mostrar: o pedido de mostrar é ignorado.
            body.put("showGoogleRating", true);

            HttpResponse<String> response = create(body);

            assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
            assertThat((List<String>) read(response, "$.amenities")).containsExactly("TAKEOUT", "DELIVERY", "NFC");
            assertThat((Boolean) read(response, "$.showGoogleRating")).isFalse();
            assertThat((Object) read(response, "$.googleRating")).isNull();
        }

        @Test
        void soFicamAsComodidadesDoTipoDeNegocio() {
            Map<String, Object> body = padaria();
            body.put("category", "Loja de roupas");
            body.put("amenities", List.of("DINE_IN", "BREAKFAST", "FITTING_ROOM", "PIX", "DELIVERY"));

            HttpResponse<String> response = create(body);

            assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
            assertThat((List<String>) read(response, "$.amenities")).containsExactly("DELIVERY", "FITTING_ROOM", "PIX");
        }

        @Test
        void catalogoDaCategoriaComOsRotulosEmPortugues() {
            HttpResponse<String> roupas = api.get("/api/amenities?category=Loja%20de%20roupas");
            HttpResponse<String> barbearia = api.get("/api/amenities?category=Barbearia");

            assertThat(roupas.statusCode()).isEqualTo(200);
            assertThat((String) read(roupas, "$.family")).isEqualTo("RETAIL");
            assertThat((List<String>) read(roupas, "$.groups[*].code")).doesNotContain("MENU");
            assertThat((List<String>) read(roupas, "$.groups[*].items[*].label"))
                    .contains("Provador", "Troca facilitada", "Pix", "Entrada acessível para cadeira de rodas")
                    .doesNotContain("Café da manhã", "Refeição no local");
            assertThat((List<String>) read(barbearia, "$.groups[*].items[*].label"))
                    .contains("Atendimento com hora marcada", "Atende sem hora marcada", "Sala de espera");
        }

        @Test
        void comodidadeQueNaoExisteE400() {
            Map<String, Object> body = padaria();
            body.put("amenities", List.of("DELIVERY", "TELETRANSPORTE"));

            assertThat(create(body).statusCode()).isEqualTo(400);
        }
    }

    @Nested
    class Criacao {

        @Test
        void cadastroManualCalculaTelefoneIdiomaFusoEContraste() {
            HttpResponse<String> response = create(padaria());

            assertThat(response.statusCode()).isEqualTo(201);
            assertThat(response.headers().firstValue("Location")).hasValueSatisfying(
                    location -> assertThat(location).startsWith("/api/clients/"));
            assertThat((String) read(response, "$.source")).isEqualTo("MANUAL");
            assertThat((String) read(response, "$.status")).isEqualTo("NOVO");
            assertThat((String) read(response, "$.countryCode")).isEqualTo("BR");
            assertThat((String) read(response, "$.phoneE164")).isEqualTo("+5544999998888");
            assertThat((String) read(response, "$.phoneInternational")).isEqualTo("+55 44 99999-8888");
            assertThat((String) read(response, "$.phoneType")).isEqualTo("MOBILE");
            assertThat((Boolean) read(response, "$.whatsappEnabled")).isTrue();
            assertThat((Boolean) read(response, "$.whatsappAuto")).isTrue();
            assertThat((String) read(response, "$.locale")).isEqualTo("pt-BR");
            assertThat((Boolean) read(response, "$.localeAuto")).isTrue();
            assertThat((String) read(response, "$.timeZone")).isEqualTo("America/Sao_Paulo");
            assertThat((Boolean) read(response, "$.timeZoneAuto")).isTrue();
            assertThat((String) read(response, "$.theme.primary")).isEqualTo("#0f766e");
            assertThat((String) read(response, "$.themeContrast.onPrimary")).isEqualTo("#ffffff");
            assertThat((List<?>) read(response, "$.themeContrast.warnings")).isEmpty();
            assertThat((Boolean) read(response, "$.hasPhoto")).isFalse();
        }

        @Test
        void fixoDesligaOWhatsappMasOCadastroPodeForcar() {
            Map<String, Object> body = padaria();
            body.put("phone", "44 3222-1234");
            HttpResponse<String> automatico = create(body);

            assertThat((String) read(automatico, "$.phoneType")).isEqualTo("FIXED_LINE");
            assertThat((Boolean) read(automatico, "$.whatsappEnabled")).isFalse();

            body.put("whatsappEnabled", true);
            HttpResponse<String> forcado = create(body);

            assertThat((Boolean) read(forcado, "$.whatsappEnabled")).isTrue();
            assertThat((Boolean) read(forcado, "$.whatsappAuto")).isFalse();
        }

        @Test
        void portugalUsaPtPtEOFusoPrincipalQuandoODddNaoDecide() {
            Map<String, Object> body = padaria();
            body.put("countryCode", "PT");
            body.put("city", "Lisboa");
            body.put("phone", "912 345 678");

            HttpResponse<String> response = create(body);

            assertThat(response.statusCode()).isEqualTo(201);
            assertThat((String) read(response, "$.phoneE164")).isEqualTo("+351912345678");
            assertThat((String) read(response, "$.locale")).isEqualTo("pt-PT");
            assertThat((String) read(response, "$.timeZone")).isEqualTo("Europe/Lisbon");
        }

        @Test
        void naAustraliaOFusoEODoEstadoPorqueOCelularNaoDiz() {
            // O caso real: Brisbane e Perth ficaram com o fuso de Sydney (1 e 3 horas adiantado).
            Map<String, Object> body = padaria();
            body.put("countryCode", "AU");
            body.put("region", "WA");
            body.put("city", "Perth");
            body.put("phone", "0412 345 678");

            HttpResponse<String> perth = create(body);

            assertThat(perth.statusCode()).isEqualTo(201);
            assertThat((String) read(perth, "$.timeZone")).isEqualTo("Australia/Perth");
            assertThat((Boolean) read(perth, "$.timeZoneAuto")).isTrue();

            body.put("region", null);
            body.put("phone", "0412 345 679");

            assertThat((String) read(create(body), "$.timeZone")).isEqualTo("Australia/Sydney");
        }

        @Test
        void idiomaEFusoPodemSerSobrescritos() {
            Map<String, Object> body = padaria();
            body.put("locale", "es");
            body.put("timeZone", "America/Manaus");

            HttpResponse<String> response = create(body);

            assertThat((String) read(response, "$.locale")).isEqualTo("es");
            assertThat((Boolean) read(response, "$.localeAuto")).isFalse();
            assertThat((String) read(response, "$.timeZone")).isEqualTo("America/Manaus");
            assertThat((Boolean) read(response, "$.timeZoneAuto")).isFalse();
        }

        @Test
        void linksSaoNormalizadosParaHttps() {
            Map<String, Object> body = padaria();
            body.put("website", "padariadavila.com.br");
            body.put("instagram", "@padaria.da.vila");
            body.put("facebook", "padariadavila");

            HttpResponse<String> response = create(body);

            assertThat((String) read(response, "$.website")).isEqualTo("https://padariadavila.com.br");
            assertThat((String) read(response, "$.instagram")).isEqualTo("https://www.instagram.com/padaria.da.vila");
            assertThat((String) read(response, "$.facebook")).isEqualTo("https://www.facebook.com/padariadavila");
        }

        @Test
        void conteudoServicosEHorarioSaoGravados() {
            Map<String, Object> body = padaria();
            body.put("tagline", "Pão quentinho desde 1998");
            body.put("services", List.of(
                    Map.of("name", "Pão francês", "price", "R$ 0,90"),
                    Map.of("name", "Bolo de cenoura", "description", "Com cobertura de chocolate")));
            body.put("openingHours", Map.of(
                    "MON", List.of(Map.of("open", "06:00", "close", "12:00"), Map.of("open", "14:00", "close", "20:00")),
                    "SUN", List.of()));
            body.put("preferredTemplate", "moderno");

            HttpResponse<String> created = create(body);
            String id = read(created, "$.id");
            HttpResponse<String> response = api.get("/api/clients/" + id);

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat((List<?>) read(response, "$.services")).hasSize(2);
            assertThat((String) read(response, "$.services[0].price")).isEqualTo("R$ 0,90");
            assertThat((String) read(response, "$.openingHours.MON[1].close")).isEqualTo("20:00");
            assertThat((List<?>) read(response, "$.openingHours.SUN")).isEmpty();
            assertThat((String) read(response, "$.preferredTemplate")).isEqualTo("moderno");
        }

        @Test
        void corSemContrasteGeraAviso() {
            Map<String, Object> body = padaria();
            @SuppressWarnings("unchecked")
            Map<String, Object> theme = (Map<String, Object>) body.get("theme");
            theme.put("accent", "#797979");

            HttpResponse<String> response = create(body);

            assertThat((List<String>) read(response, "$.themeContrast.warnings"))
                    .singleElement().asString().contains("#797979");
        }
    }

    @Nested
    class ComposicaoEInformacoesLegais {

        @Test
        void aComposicaoEGravadaNaOrdemSemLinhasVazias() {
            Map<String, Object> body = padaria();
            body.put("services", List.of(
                    Map.of("name", "Gold", "price", "Small Car €120 | SUV €150",
                            "includes", List.of("  Exterior cleaning ", "   ", "Vacuum cleaning")),
                    Map.of("name", "Pão francês", "price", "R$ 18/kg")));

            HttpResponse<String> response = api.get("/api/clients/" + read(create(body), "$.id"));

            assertThat((List<String>) read(response, "$.services[0].includes"))
                    .containsExactly("Exterior cleaning", "Vacuum cleaning");
            assertThat((String) read(response, "$.services[0].price")).isEqualTo("Small Car €120 | SUV €150");
            // Sem o campo (telas antigas): lista vazia, nunca nulo.
            assertThat((List<?>) read(response, "$.services[1].includes")).isEmpty();
        }

        @Test
        void cadastroAntigoNoBancoSemOCampoContinuaAbrindo() {
            String id = read(create(padaria()), "$.id");
            jdbc.update("update client set services = ?::jsonb where id = ?::uuid",
                    "[{\"name\":\"Corte\",\"description\":null,\"price\":\"R$ 35\"}]", id);

            HttpResponse<String> response = api.get("/api/clients/" + id);

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat((List<?>) read(response, "$.services[0].includes")).isEmpty();
        }

        @Test
        void limitesDaComposicaoVoltamPorCampo() {
            Map<String, Object> body = padaria();
            body.put("services", List.of(
                    Map.of("name", "A", "includes", List.of("ok", "x".repeat(121))),
                    Map.of("name", "B", "includes", java.util.Collections.nCopies(31, "item")),
                    Map.of("name", "C", "price", "9".repeat(81))));

            HttpResponse<String> response = create(body);

            assertThat(response.statusCode()).isEqualTo(400);
            Map<String, String> errors = read(response, "$.errors");
            assertThat(errors).containsOnlyKeys("services[0].includes[1]", "services[1].includes", "services[2].price");
            assertThat(errors.get("services[1].includes")).isEqualTo("No máximo 30 linhas.");
        }

        @Test
        void informacoesLegaisSaoOpcionais() {
            Map<String, Object> body = padaria();
            assertThat((Object) read(create(body), "$.legalInfo")).isNull();

            body.put("legalInfo", "  Padaria Central Lda · NIF 501234567  ");
            String id = read(create(body), "$.id");
            assertThat((String) read(api.get("/api/clients/" + id), "$.legalInfo"))
                    .isEqualTo("Padaria Central Lda · NIF 501234567");

            body.put("legalInfo", "x".repeat(301));
            assertThat((String) read(create(body), "$.errors.legalInfo")).isEqualTo("No máximo 300 caracteres.");
        }

        @Test
        void atendeNoClientePeloRamoQuandoNaoVemEPeloCadastroQuandoVem() {
            Map<String, Object> body = padaria();
            assertThat((Boolean) read(create(body), "$.servesAtCustomer")).isFalse();

            body.put("category", "Eletricista");
            String id = read(create(body), "$.id");
            assertThat((Boolean) read(api.get("/api/clients/" + id), "$.servesAtCustomer")).isTrue();

            // A caixa do cadastro manda: desmarcada no eletricista, marcada na padaria.
            body.put("servesAtCustomer", false);
            assertThat((Boolean) read(create(body), "$.servesAtCustomer")).isFalse();
            body.put("category", "Padaria");
            body.put("servesAtCustomer", true);
            assertThat((Boolean) read(create(body), "$.servesAtCustomer")).isTrue();
        }
    }

    @Nested
    class Depoimentos {

        @Test
        void saoGravadosNaOrdemSemEspacosNasPontasESaemAoEditarComListaVazia() {
            Map<String, Object> body = padaria();
            body.put("testimonials", List.of(
                    Map.of("text", "  Melhor pão da cidade.\nSempre quentinho.  ", "author", " Maria S. ", "rating", 5),
                    Map.of("text", "Atendimento rápido.", "author", "João P.", "rating", 4)));

            String id = read(create(body), "$.id");
            HttpResponse<String> response = api.get("/api/clients/" + id);

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat((List<String>) read(response, "$.testimonials[*].author")).containsExactly("Maria S.", "João P.");
            assertThat((String) read(response, "$.testimonials[0].text"))
                    .isEqualTo("Melhor pão da cidade.\nSempre quentinho.");
            assertThat((List<Integer>) read(response, "$.testimonials[*].rating")).containsExactly(5, 4);

            body.put("testimonials", List.of());
            HttpResponse<String> edited = api.put("/api/clients/" + id, json(body));
            assertThat((List<?>) read(edited, "$.testimonials")).isEmpty();
        }

        @Test
        void cadastroSemOCampoFicaComListaVazia() {
            HttpResponse<String> response = create(padaria());

            assertThat(response.statusCode()).isEqualTo(201);
            assertThat((List<?>) read(response, "$.testimonials")).isEmpty();
        }

        @Test
        void textoAutorENotaInvalidosVoltamPorCampo() {
            Map<String, Object> body = padaria();
            body.put("testimonials", List.of(
                    Map.of("text", "   ", "author", "Ana", "rating", 5),
                    Map.of("text", "Ótimo.", "author", "", "rating", 5),
                    Map.of("text", "Ótimo.", "author", "Ana", "rating", 0),
                    Map.of("text", "x".repeat(401), "author", "a".repeat(61), "rating", 6),
                    Map.of("text", "Ótimo.", "author", "Ana")));

            HttpResponse<String> response = create(body);

            assertThat(response.statusCode()).isEqualTo(400);
            Map<String, String> errors = read(response, "$.errors");
            assertThat(errors).containsOnlyKeys("testimonials[0].text", "testimonials[1].author",
                    "testimonials[2].rating", "testimonials[3].text", "testimonials[3].author",
                    "testimonials[3].rating", "testimonials[4].rating");
            assertThat(errors.get("testimonials[0].text")).isEqualTo("Escreva o depoimento.");
            assertThat(errors.get("testimonials[2].rating")).isEqualTo("Dê uma nota de 1 a 5.");
            assertThat(jdbc.queryForObject("select count(*) from client", Integer.class)).isZero();
        }

        @Test
        void noMaximoSeis() {
            Map<String, Object> body = padaria();
            body.put("testimonials", java.util.Collections.nCopies(7,
                    Map.of("text", "Ótimo.", "author", "Ana", "rating", 5)));

            HttpResponse<String> response = create(body);

            assertThat(response.statusCode()).isEqualTo(400);
            assertThat((String) read(response, "$.errors.testimonials")).isEqualTo("No máximo 6 depoimentos.");

            body.put("testimonials", java.util.Collections.nCopies(6,
                    Map.of("text", "Ótimo.", "author", "Ana", "rating", 5)));
            assertThat(create(body).statusCode()).isEqualTo(201);
        }
    }

    @Nested
    class Validacao {

        @Test
        void camposObrigatoriosVazios() {
            HttpResponse<String> response = api.post("/api/clients", "{}");

            assertThat(response.statusCode()).isEqualTo(400);
            Map<String, String> errors = read(response, "$.errors");
            assertThat(errors).containsKeys("businessName", "category", "countryCode", "city", "phone", "theme");
        }

        @Test
        void telefoneLinkPerigosoIdiomaEFusoInvalidosVoltamPorCampo() {
            Map<String, Object> body = padaria();
            body.put("phone", "123");
            body.put("website", "javascript:alert(1)");
            body.put("instagram", "https://evil.example/padaria");
            body.put("locale", "xx");
            body.put("timeZone", "Lua/Base_Alfa");

            HttpResponse<String> response = create(body);

            assertThat(response.statusCode()).isEqualTo(400);
            Map<String, String> errors = read(response, "$.errors");
            assertThat(errors).containsOnlyKeys("phone", "website", "instagram", "locale", "timeZone");
            assertThat(jdbc.queryForObject("select count(*) from client", Integer.class)).isZero();
        }

        @Test
        void corForaDoFormatoEServicoSemNome() {
            Map<String, Object> body = padaria();
            body.put("theme", Map.of("primary", "red", "mode", "light", "fontPair", "moderna"));
            body.put("services", List.of(Map.of("price", "R$ 10")));

            HttpResponse<String> response = create(body);

            assertThat(response.statusCode()).isEqualTo(400);
            Map<String, String> errors = read(response, "$.errors");
            assertThat(errors).containsKeys("theme.primary", "services[0].name");
        }

        @Test
        void valorForaDaListaDeFontesEh400() {
            Map<String, Object> body = padaria();
            body.put("theme", Map.of("primary", "#0f766e", "mode", "light", "fontPair", "comic-sans"));

            assertThat(create(body).statusCode()).isEqualTo(400);
        }

        @Test
        void paisInexistente() {
            Map<String, Object> body = padaria();
            body.put("countryCode", "XX");

            HttpResponse<String> response = create(body);

            assertThat((String) read(response, "$.errors.countryCode")).isEqualTo("País inválido.");
        }
    }

    @Nested
    class EdicaoListaEExclusao {

        @Test
        void editarRecalculaOTelefone() {
            String id = read(create(padaria()), "$.id");
            Map<String, Object> body = padaria();
            body.put("phone", "44 3222-1234");
            body.put("businessName", "Padaria da Vila (filial)");

            HttpResponse<String> response = api.put("/api/clients/" + id, json(body));

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat((String) read(response, "$.businessName")).isEqualTo("Padaria da Vila (filial)");
            assertThat((String) read(response, "$.phoneType")).isEqualTo("FIXED_LINE");
            assertThat((Boolean) read(response, "$.whatsappEnabled")).isFalse();
        }

        @Test
        void listaFiltraPorNomeCidadeOuTelefoneEPagina() {
            create(padaria());
            Map<String, Object> barbearia = padaria();
            barbearia.put("businessName", "Barbearia Navalha");
            barbearia.put("category", "Barbearia");
            barbearia.put("city", "Londrina");
            barbearia.put("phone", "(43) 99876-5432");
            create(barbearia);

            assertThat((Integer) read(api.get("/api/clients"), "$.totalItems")).isEqualTo(2);
            assertThat((List<String>) read(api.get("/api/clients?q=navalha"), "$.items[*].businessName"))
                    .containsExactly("Barbearia Navalha");
            assertThat((List<String>) read(api.get("/api/clients?q=MARING"), "$.items[*].businessName"))
                    .containsExactly("Padaria da Vila");
            assertThat((List<String>) read(api.get("/api/clients?q=98765"), "$.items[*].businessName"))
                    .containsExactly("Barbearia Navalha");

            HttpResponse<String> page = api.get("/api/clients?size=1&page=1");
            assertThat((List<?>) read(page, "$.items")).hasSize(1);
            assertThat((Integer) read(page, "$.totalPages")).isEqualTo(2);
        }

        @Test
        void listaMostraDesdeQuandoEstaNoStatusEFiltraPorDataEHora() {
            String padaria = read(create(padaria()), "$.id");
            Map<String, Object> body = padaria();
            body.put("businessName", "Barbearia Navalha");
            body.put("phone", "(43) 99876-5432");
            String barbearia = read(create(body), "$.id");
            // Padaria: nova, cadastrada em 01/12. Barbearia: cadastrada antes, mas recusou em 04/12 às 15:30
            // — a data é a do resultado, não a do cadastro nem a da última edição.
            jdbc.update("update client set created_at = '2026-12-01T10:00:00Z' where id = ?::uuid", padaria);
            jdbc.update("update client set status = 'RECUSOU', created_at = '2026-11-20T08:00:00Z' where id = ?::uuid",
                    barbearia);
            jdbc.update("insert into outcome (client_id, result, refusal_reason, decided_at) "
                    + "values (?::uuid, 'RECUSOU', 'PRECO', '2026-12-04T15:30:00Z')", barbearia);

            List<Map<String, Object>> items = read(api.get("/api/clients"), "$.items");
            assertThat(items).extracting(i -> i.get("businessName"), i -> i.get("statusSince")).contains(
                    tuple("Padaria da Vila", "2026-12-01T10:00:00Z"),
                    tuple("Barbearia Navalha", "2026-12-04T15:30:00Z"));

            assertThat(names("/api/clients?since=2026-12-04T00:00:00Z&until=2026-12-05T00:00:00Z"))
                    .containsExactly("Barbearia Navalha");
            assertThat(names("/api/clients?until=2026-12-02T00:00:00Z")).containsExactly("Padaria da Vila");
            // O início entra e o fim não: 15:30 em ponto está em "desde 15:30" e fora de "até 15:30".
            assertThat(names("/api/clients?since=2026-12-04T15:30:00Z")).containsExactly("Barbearia Navalha");
            assertThat(names("/api/clients?until=2026-12-04T15:30:00Z")).containsExactly("Padaria da Vila");
            assertThat(names("/api/clients?status=RECUSOU&until=2026-12-04T15:30:00Z")).isEmpty();

            HttpResponse<String> backwards = api.get("/api/clients?since=2026-12-05T00:00:00Z&until=2026-12-04T00:00:00Z");
            assertThat(backwards.statusCode()).isEqualTo(400);
            assertThat((String) read(backwards, "$.errors.since")).isEqualTo("A data inicial precisa ser antes da final.");
        }

        @Test
        void dataDaVitrineGeradaEhAPrimeiraVitrineENaFilaContaOItemJaLiberado() {
            String padaria = read(create(padaria()), "$.id");
            Map<String, Object> body = padaria();
            body.put("businessName", "Barbearia Navalha");
            body.put("phone", "(43) 99876-5432");
            String barbearia = read(create(body), "$.id");
            jdbc.update("update client set status = 'VITRINE_GERADA' where id = ?::uuid", padaria);
            jdbc.update("update client set status = 'NA_FILA' where id = ?::uuid", barbearia);
            // Regerar a vitrine não muda o status: a data continua a da primeira.
            showcase(padaria, 1, "2026-12-02T09:00:00Z");
            showcase(padaria, 2, "2026-12-03T09:00:00Z");
            String vitrine = showcase(barbearia, 1, "2026-12-01T09:00:00Z");
            String queue = jdbc.queryForObject("""
                    insert into daily_queue (queue_date, cap_applied, generated_at)
                    values ('2020-01-01', 20, '2026-12-05T10:00:00Z') returning id::text""", String.class);
            try {
                // LIBERADO: já pode ser enviado, mas o cliente continua "Na fila".
                jdbc.update("""
                        insert into daily_queue_item (queue_id, client_id, showcase_id, position, selection_reason, status)
                        values (?::uuid, ?::uuid, ?::uuid, 1, 'SCORE', 'LIBERADO')""", queue, barbearia, vitrine);

                List<Map<String, Object>> items = read(api.get("/api/clients"), "$.items");
                assertThat(items).extracting(i -> i.get("businessName"), i -> i.get("statusSince")).contains(
                        tuple("Padaria da Vila", "2026-12-02T09:00:00Z"),
                        tuple("Barbearia Navalha", "2026-12-05T10:00:00Z"));
            } finally {
                jdbc.update("delete from daily_queue where id = ?::uuid", queue);
            }
        }

        private String showcase(String clientId, int version, String at) {
            return jdbc.queryForObject("""
                    insert into showcase (client_id, template_code, version, slug, data_snapshot, html, created_at)
                    values (?::uuid, 'classico', ?, ?, '{}', '<html></html>', ?::timestamptz) returning id::text""",
                    String.class, clientId, version, "slug-" + clientId + "-" + version, at);
        }

        private List<String> names(String path) {
            return read(api.get(path), "$.items[*].businessName");
        }

        @Test
        void excluirRemoveOCadastro() {
            String id = read(create(padaria()), "$.id");

            assertThat(api.delete("/api/clients/" + id).statusCode()).isEqualTo(204);
            assertThat(api.get("/api/clients/" + id).statusCode()).isEqualTo(404);
        }

        @Test
        void idInexistenteEh404ComProblemDetail() {
            HttpResponse<String> response = api.get("/api/clients/00000000-0000-0000-0000-000000000000");

            assertThat(response.statusCode()).isEqualTo(404);
            assertThat((String) read(response, "$.detail")).isEqualTo("Cliente não encontrado.");
        }
    }

    @Nested
    class Referencias {

        @Test
        void paisesVemComNomeEmPortuguesEPadroes() {
            HttpResponse<String> response = api.get("/api/countries");

            assertThat((List<String>) read(response, "$[?(@.code == 'BR')].name")).containsExactly("Brasil");
            assertThat((List<String>) read(response, "$[?(@.code == 'BR')].defaultLocale")).containsExactly("pt-BR");
            assertThat((List<Boolean>) read(response, "$[?(@.code == 'JP')].mapped")).containsExactly(false);
            assertThat((List<String>) read(response, "$[?(@.code == 'JP')].defaultLocale")).containsExactly("en");
        }

        @Test
        void inspecaoDeTelefoneAoVivo() {
            HttpResponse<String> response = api.get("/api/phone-numbers/inspect?number=44%203222-1234&country=BR");

            assertThat((Boolean) read(response, "$.valid")).isTrue();
            assertThat((String) read(response, "$.type")).isEqualTo("FIXED_LINE");
            assertThat((Boolean) read(response, "$.whatsappLikely")).isFalse();
        }
    }
}
