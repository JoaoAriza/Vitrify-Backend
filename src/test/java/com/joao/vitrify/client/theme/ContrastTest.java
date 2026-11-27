package com.joao.vitrify.client.theme;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class ContrastTest {

    @Test
    void razaoEntreBrancoEPretoEh21() {
        assertThat(Contrast.ratio("#ffffff", "#000000")).isCloseTo(21.0, within(0.01));
        assertThat(Contrast.ratio("#777777", "#777777")).isCloseTo(1.0, within(0.001));
    }

    @Test
    void escolheTextoBrancoSobreCorEscuraEEscuroSobreCorClara() {
        assertThat(Contrast.bestTextOn("#0f766e").color()).isEqualTo(Contrast.LIGHT_TEXT);
        assertThat(Contrast.bestTextOn("#ffeb3b").color()).isEqualTo(Contrast.DARK_TEXT);
    }

    @Test
    void temaComCoresBoasNaoGeraAviso() {
        var theme = new Theme("#0f766e", "#1e293b", "#f59e0b", ThemeMode.LIGHT, FontPair.MODERNA);

        var report = Contrast.report(theme);

        assertThat(report.onPrimary()).isEqualTo("#ffffff");
        assertThat(report.primaryRatio()).isGreaterThanOrEqualTo(4.5);
        assertThat(report.warnings()).isEmpty();
    }

    @Test
    void corDeMeioTomQueNaoPassaComNenhumTextoGeraAvisoComARazao() {
        // #797979 (cinza médio): branco e escuro dão ~4.3:1 — nenhum chega a 4.5.
        var theme = new Theme("#0f766e", null, "#797979", ThemeMode.LIGHT, FontPair.MODERNA);

        var report = Contrast.report(theme);

        assertThat(report.warnings()).singleElement().asString()
                .contains("de destaque").contains("#797979").contains(":1");
    }

    @Test
    void arredondaParaBaixoParaNuncaAprovarNoLimite() {
        double ratio = Contrast.bestTextOn("#797979").ratio();
        assertThat(ratio).isLessThan(4.5);
        assertThat(ratio * 10).isEqualTo(Math.floor(ratio * 10));
    }
}
