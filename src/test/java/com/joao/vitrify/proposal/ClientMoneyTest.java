package com.joao.vitrify.proposal;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** O preço sai como o cliente lê: idioma e país dele, sem centavos em valor redondo. */
class ClientMoneyTest {

    @ParameterizedTest(name = "{0} {1} para {2}/{3} = {4}")
    @CsvSource(delimiter = '|', textBlock = """
            1590    | BRL | pt-BR | BR | R$ 1.590
            1590.00 | BRL | pt-BR | BR | R$ 1.590
            69.90   | BRL | pt-BR | BR | R$ 69,90
            1245    | EUR | de    | DE | 1.245 €
            1245    | EUR | fr    | FR | 1 245 €
            2490    | PLN | pl    | PL | 2 490 zł
            1250    | GBP | en    | GB | £1,250
            1250.5  | USD | en    | US | $1,250.50
            1500    | MXN | es    | MX | $1,500
            """)
    void formataNoIdiomaEPaisDoCliente(BigDecimal value, String currency, String locale, String country,
                                       String expected) {
        assertThat(ClientMoney.format(value, currency, locale, country)).isEqualTo(expected);
    }

    /** Na Argentina a tabela é em dólar: "$" sozinho seria lido como peso. */
    @ParameterizedTest
    @CsvSource({"es, AR", "pt-BR, BR"})
    void dolarForaDosEstadosUnidosNaoSaiSoComCifrao(String locale, String country) {
        assertThat(ClientMoney.format(new BigDecimal("150"), "USD", locale, country))
                .contains("US").endsWith("150");
    }
}
