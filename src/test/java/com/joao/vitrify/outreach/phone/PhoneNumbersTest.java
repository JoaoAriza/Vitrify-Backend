package com.joao.vitrify.outreach.phone;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Tabela de casos por país (HANDOFF §8: "parse de telefone por país"). */
class PhoneNumbersTest {

    private final PhoneNumbers phones = new PhoneNumbers();

    @ParameterizedTest(name = "{0} em {1} → {2} ({3})")
    @CsvSource({
        // Brasil: celular com o 9, fixo de Maringá
        "'(44) 99999-8888',  BR, +5544999998888, MOBILE",
        "'44 3222-1234',     BR, +554432221234,  FIXED_LINE",
        "'+55 11 98765-4321', BR, +5511987654321, MOBILE",
        // Portugal
        "'912 345 678',      PT, +351912345678,  MOBILE",
        "'213 456 789',      PT, +351213456789,  FIXED_LINE",
        // Alemanha
        "'0151 23456789',    DE, +4915123456789, MOBILE",
        // EUA não distingue fixo de celular
        "'(212) 736-5000',   US, +12127365000,   FIXED_LINE_OR_MOBILE",
    })
    void normalizaParaE164EClassificaOTipo(String raw, String country, String e164, String type) {
        PhoneInfo info = phones.inspect(raw, country);

        assertThat(info.valid()).isTrue();
        assertThat(info.e164()).isEqualTo(e164);
        assertThat(info.type()).isEqualTo(type);
    }

    @Test
    void celularEIndistinguivelTemWhatsappProvavelFixoNao() {
        assertThat(phones.inspect("(44) 99999-8888", "BR").whatsappLikely()).isTrue();
        assertThat(phones.inspect("(212) 736-5000", "US").whatsappLikely()).isTrue();
        assertThat(phones.inspect("44 3222-1234", "BR").whatsappLikely()).isFalse();
    }

    @Test
    void numeroComDdiDeOutroPaisValeEDizODaRegiao() {
        PhoneInfo info = phones.inspect("+351 912 345 678", "BR");

        assertThat(info.valid()).isTrue();
        assertThat(info.region()).isEqualTo("PT");
    }

    @Test
    void dddDoBrasilApontaOFuso() {
        assertThat(phones.inspect("(44) 99999-8888", "BR").timeZone()).isEqualTo("America/Sao_Paulo");
        assertThat(phones.inspect("(92) 99999-8888", "BR").timeZone()).isEqualTo("America/Manaus");
    }

    @Test
    void lixoOuNumeroCurtoEhInvalido() {
        assertThat(phones.inspect("123", "BR").valid()).isFalse();
        assertThat(phones.inspect("abc", "BR").valid()).isFalse();
        assertThat(phones.inspect("", "BR").valid()).isFalse();
        assertThat(phones.inspect("(44) 99999-8888", null).valid()).isFalse();
    }

    /** A parte que aparece igual em qualquer jeito de escrever o número num site. */
    @Test
    void finalDoNumeroSemDdiNemZeroDeTronco() {
        assertThat(phones.lastDigits("+353 87 123 4567", "IE")).isEqualTo("71234567");
        assertThat(phones.lastDigits("087 123 4567", "IE")).isEqualTo("71234567");
        assertThat(phones.lastDigits("(44) 99999-8888", "BR")).isEqualTo("99998888");
        assertThat(phones.lastDigits("123", "BR")).isNull();
        assertThat(phones.lastDigits(null, "BR")).isNull();
    }

    @Test
    void formataE164GravadoParaExibir() {
        assertThat(phones.formatInternational("+5544999998888")).isEqualTo("+55 44 99999-8888");
    }
}
