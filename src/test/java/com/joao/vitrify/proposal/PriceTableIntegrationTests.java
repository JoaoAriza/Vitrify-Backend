package com.joao.vitrify.proposal;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Níveis e a tabela de preços por país (planilha do dono, V14). */
class PriceTableIntegrationTests extends LoggedInIntegrationTest {

    /** A tabela do seed é usada por outras classes de teste: a Espanha (fora do seed) é a cobaia. */
    @AfterEach
    void removeSpain() {
        jdbc.update("delete from tier_price where country_code = 'ES'");
    }

    @Test
    void osCincoNiveisComOQueIncluiEQuandoOferecer() {
        String tiers = api.get("/api/tiers").body();

        assertThat((List<Integer>) JsonPath.read(tiers, "$[*].number")).containsExactly(1, 2, 3, 4, 5);
        assertThat((String) JsonPath.read(tiers, "$[2].name")).isEqualTo("Site com Agenda e Painel");
        assertThat((List<String>) JsonPath.read(tiers, "$[2].items")).contains("Agendamento de horários pelo site");
        assertThat((String) JsonPath.read(tiers, "$[2].trigger")).contains("marquem horário");
        assertThat((String) JsonPath.read(tiers, "$[2].infraCost")).isEqualTo("R$ 40 a R$ 90/mês");
    }

    @Test
    void osPrecosDaPlanilhaVieramNaMigracao() {
        String table = api.get("/api/tier-prices").body();

        assertThat((List<String>) JsonPath.read(table, "$[*].countryCode")).hasSize(16).contains("BR", "PL", "AR")
                .doesNotContain("ES");
        assertThat(JsonPath.<List<Integer>>read(table, "$[*].prices.length()")).containsOnly(5);
        assertThat((List<String>) JsonPath.read(table, "$[*].countryName")).startsWith("Alemanha", "Argentina");
        assertThat((List<String>) JsonPath.read(table, "$[?(@.countryCode == 'AR')].currency")).containsExactly("USD");
        // Linha do Brasil, nível 3, como está na planilha.
        String br = "$[?(@.countryCode == 'BR')].prices[2]";
        assertThat((List<Integer>) JsonPath.read(table, br + ".setupMin")).containsExactly(1590);
        assertThat((List<Integer>) JsonPath.read(table, br + ".setupMax")).containsExactly(2550);
        assertThat((List<Integer>) JsonPath.read(table, br + ".monthlyMin")).containsExactly(152);
        assertThat((List<Integer>) JsonPath.read(table, br + ".monthlyMax")).containsExactly(218);
    }

    @Test
    void paisForaDaPlanilhaGanhaTabelaEOutraTrocaTudo() {
        HttpResponse<String> created = api.put("/api/tier-prices/es", """
                {"currency":"eur","prices":[
                  {"tier":1,"setupMin":249,"setupMax":399.90,"monthlyMin":29,"monthlyMax":49},
                  {"tier":2,"setupMin":498,"setupMax":800,"monthlyMin":46,"monthlyMax":78}]}""");

        assertThat(created.statusCode()).as(created.body()).isEqualTo(200);
        assertThat((String) JsonPath.read(created.body(), "$.countryName")).isEqualTo("Espanha");
        assertThat((String) JsonPath.read(created.body(), "$.currency")).isEqualTo("EUR");
        assertThat((Double) JsonPath.read(created.body(), "$.prices[0].setupMax")).isEqualTo(399.9);

        HttpResponse<String> replaced = api.put("/api/tier-prices/ES", """
                {"currency":"EUR","prices":[{"tier":1,"setupMin":300,"setupMax":300,"monthlyMin":0,"monthlyMax":0}]}""");

        assertThat((List<Integer>) JsonPath.read(replaced.body(), "$.prices[*].tier")).containsExactly(1);
        assertThat((Integer) JsonPath.read(replaced.body(), "$.prices[0].setupMin")).isEqualTo(300);
    }

    @Test
    void precoErradoDizQualNivelENadaMuda() {
        HttpResponse<String> response = api.put("/api/tier-prices/ES", """
                {"currency":"XX","prices":[
                  {"tier":1,"setupMin":500,"setupMax":400,"monthlyMin":29,"monthlyMax":49},
                  {"tier":2,"setupMin":500,"setupMax":800,"monthlyMin":29},
                  {"tier":3,"setupMin":-1,"setupMax":800,"monthlyMin":29,"monthlyMax":49},
                  {"tier":7,"setupMin":1,"setupMax":2,"monthlyMin":1,"monthlyMax":2}]}""");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(response.body(), "$.errors.currency")).contains("Moeda inválida");
        assertThat((String) JsonPath.read(response.body(), "$.errors.tier1")).contains("menor que o mínimo");
        assertThat((String) JsonPath.read(response.body(), "$.errors.tier2")).contains("quatro valores");
        assertThat((String) JsonPath.read(response.body(), "$.errors.tier3")).contains("entre 0 e");
        assertThat((String) JsonPath.read(response.body(), "$.errors.tier7")).contains("1 a 5");
        assertThat(api.put("/api/tier-prices/ES", "{\"currency\":\"EUR\",\"prices\":[]}").statusCode()).isEqualTo(400);
        assertThat(api.put("/api/tier-prices/ZZ", "{\"currency\":\"EUR\",\"prices\":[]}").statusCode()).isEqualTo(404);
        assertThat(jdbc.queryForObject("select count(*) from tier_price where country_code = 'ES'", Integer.class))
                .isZero();
    }
}
