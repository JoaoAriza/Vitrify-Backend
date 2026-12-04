package com.joao.vitrify.showcase.video;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/** Roteiro do HANDOFF §4.4.1: 1 s parado, rolagem constante a 320 px/s, 1,5 s parado, 8–45 s. */
class ScrollPlanTest {

    @Test
    void paginaMediaRolaA320PxPorSegundoComAsParadas() {
        ScrollPlan plan = ScrollPlan.of(844 + 4000, 844); // 4000 px → 12,5 s + 0,8 s das rampas

        assertThat(plan.durationMillis()).isEqualTo(15_800); // 1 + 13,3 + 1,5
        assertThat(plan.frameCount()).isEqualTo(948);
        // Parado no topo durante o 1º segundo (60 quadros) e no rodapé no último 1,5 s (90).
        for (int f = 0; f <= 60; f++) {
            assertThat(plan.scrollYAt(f)).isZero();
        }
        for (int f = plan.frameCount() - 90; f < plan.frameCount(); f++) {
            assertThat(plan.scrollYAt(f)).isEqualTo(4000);
        }
    }

    /** O que fazia o vídeo parecer acelerado: no meio da página, passava ao triplo da velocidade média. */
    @Test
    void nenhumTrechoPassaDaVelocidadeDeLeitura() {
        ScrollPlan plan = ScrollPlan.of(5000, 844);
        double perFrame = ScrollPlan.SPEED_PX_S / ScrollPlan.FPS;
        double previous = 0;
        for (int f = 1; f < plan.frameCount(); f++) {
            double step = plan.scrollYAt(f) - previous;
            // Nunca volta; 1/3 de px de folga é o arredondamento da posição.
            assertThat(step).isBetween(0.0, perFrame + 0.34);
            previous = plan.scrollYAt(f);
        }
    }

    @Test
    void comecaEParaDevagarENoMeioAndaReto() {
        ScrollPlan plan = ScrollPlan.of(5000, 844);
        int first = 60;
        int last = plan.frameCount() - 90;
        int middle = (first + last) / 2;
        double inOneSecond = plan.scrollYAt(middle + 60) - plan.scrollYAt(middle);

        assertThat(inOneSecond).isCloseTo(ScrollPlan.SPEED_PX_S, within(0.7));
        assertThat(plan.scrollYAt(middle) - plan.scrollYAt(middle - 60)).isCloseTo(inOneSecond, within(0.7));
        // Os primeiros e os últimos 10 quadros andam bem menos que 10 quadros do meio.
        double tenFrames = inOneSecond / 6;
        assertThat(plan.scrollYAt(first + 10) - plan.scrollYAt(first)).isBetween(1.0, tenFrames / 4);
        assertThat(plan.scrollYAt(last) - plan.scrollYAt(last - 10)).isBetween(1.0, tenFrames / 4);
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
    void paginaEnormeDuraNoMaximo45SegundosERolaMaisRapido() {
        ScrollPlan plan = ScrollPlan.of(30_000, 844);

        assertThat(plan.durationMillis()).isEqualTo(45_000);
        assertThat(plan.frameCount()).isEqualTo(2700);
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

    /** No máximo de duração ainda há bitrate para o texto do envio.mp4 não borrar. */
    @Test
    void videoMaisLongoAindaCabeEm15MbSemBorrar() {
        double kbps = 0.95 * 15 * 8388.608 / ScrollPlan.MAX_TOTAL_S;

        assertThat(kbps).isGreaterThanOrEqualTo(Ffmpeg.MIN_SEND_KBPS);
    }
}
