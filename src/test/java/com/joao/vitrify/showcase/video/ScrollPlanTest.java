package com.joao.vitrify.showcase.video;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/** Roteiro do HANDOFF §4.4.1: 1 s parado, rolagem cúbica a ~700 px/s, 1,5 s parado, 8–20 s. */
class ScrollPlanTest {

    @Test
    void paginaMediaRolaA700PxPorSegundoComAsParadas() {
        ScrollPlan plan = ScrollPlan.of(844 + 4200, 844); // 4200 px → 6 s de rolagem

        assertThat(plan.durationMillis()).isEqualTo(8500); // 1 + 6 + 1,5
        assertThat(plan.frameCount()).isEqualTo(510);
        // Parado no topo durante o 1º segundo (60 quadros) e no rodapé no último 1,5 s (90).
        for (int f = 0; f <= 60; f++) {
            assertThat(plan.scrollYAt(f)).isZero();
        }
        for (int f = plan.frameCount() - 90; f < plan.frameCount(); f++) {
            assertThat(plan.scrollYAt(f)).isEqualTo(4200);
        }
    }

    @Test
    void rolagemNuncaVoltaEAceleraEDesacelera() {
        ScrollPlan plan = ScrollPlan.of(5000, 844);
        double previous = 0;
        for (int f = 0; f < plan.frameCount(); f++) {
            double y = plan.scrollYAt(f);
            assertThat(y).isGreaterThanOrEqualTo(previous);
            previous = y;
        }
        // Easing cúbico: o meio da rolagem anda mais rápido que o começo.
        int start = 61;
        int middle = 60 + (int) ((plan.frameCount() - 150) / 2.0);
        double startStep = plan.scrollYAt(start + 1) - plan.scrollYAt(start);
        double middleStep = plan.scrollYAt(middle + 1) - plan.scrollYAt(middle);
        assertThat(middleStep).isGreaterThan(startStep * 5);
    }

    @Test
    void paginaCurtaDuraNoMinimo8Segundos() {
        ScrollPlan plan = ScrollPlan.of(1000, 844);

        assertThat(plan.durationMillis()).isEqualTo(8000);
        assertThat(plan.scrollYAt(plan.frameCount() - 1)).isEqualTo(156);
    }

    @Test
    void paginaMenorQueATelaFicaParada() {
        ScrollPlan plan = ScrollPlan.of(600, 844);

        assertThat(plan.distance()).isZero();
        assertThat(plan.durationMillis()).isEqualTo(8000);
        assertThat(plan.scrollYAt(240)).isZero();
    }

    @Test
    void paginaEnormeDuraNoMaximo20SegundosERolaMaisRapido() {
        ScrollPlan plan = ScrollPlan.of(30_000, 844);

        assertThat(plan.durationMillis()).isEqualTo(20_000);
        assertThat(plan.frameCount()).isEqualTo(1200);
        assertThat(plan.scrollYAt(plan.frameCount() - 1)).isEqualTo(30_000 - 844);
    }

    @Test
    void posicoesEmTercosDePixel() {
        ScrollPlan plan = ScrollPlan.of(3000, 844);
        for (int f = 0; f < plan.frameCount(); f += 7) {
            double thirds = plan.scrollYAt(f) * 3;
            assertThat(thirds).isCloseTo(Math.rint(thirds), within(1e-9));
        }
    }

    @Test
    void easingNasPontas() {
        assertThat(ScrollPlan.easeInOutCubic(0)).isZero();
        assertThat(ScrollPlan.easeInOutCubic(0.5)).isCloseTo(0.5, within(1e-12));
        assertThat(ScrollPlan.easeInOutCubic(1)).isCloseTo(1, within(1e-12));
    }
}
