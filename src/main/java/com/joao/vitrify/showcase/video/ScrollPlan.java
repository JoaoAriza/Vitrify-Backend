package com.joao.vitrify.showcase.video;

/**
 * Roteiro do vídeo (HANDOFF §4.4.1): 1,0 s parado no topo → rolagem em velocidade constante
 * ({@link #SPEED_PX_S}, uma tela a cada 2,6 s, para dar tempo de ler) → 1,5 s parado no rodapé.
 * A rolagem só acelera no começo e freia no fim ({@link #RAMP_S}). O easing cúbico de antes
 * passava ao triplo da velocidade média no meio da página, que é onde estão os serviços.
 *
 * <p>Duração total de 8 a 45 s: página curta rola mais devagar; só a que não cabe em 45 s rola mais
 * rápido. Com mais que isso, o envio.mp4 borraria para caber em 15 MB (Ffmpeg.MIN_SEND_KBPS).
 *
 * <p>Puro (sem navegador): dado o tamanho da página, diz a posição de rolagem de cada quadro.
 * Mesmo tamanho de página = mesmas posições = mesmo vídeo.
 */
public final class ScrollPlan {

    public static final int FPS = 60;
    static final double HOLD_TOP_S = 1.0;
    static final double HOLD_BOTTOM_S = 1.5;
    static final double SPEED_PX_S = 320;
    static final double RAMP_S = 0.8;
    static final double MIN_TOTAL_S = 8;
    static final double MAX_TOTAL_S = 45;

    private final int distance;
    private final double scrollSeconds;
    private final int frames;

    private ScrollPlan(int distance, double scrollSeconds, int frames) {
        this.distance = distance;
        this.scrollSeconds = scrollSeconds;
        this.frames = frames;
    }

    /**
     * @param pageHeight     altura total do documento (px CSS)
     * @param viewportHeight altura da tela (px CSS)
     */
    public static ScrollPlan of(int pageHeight, int viewportHeight) {
        int distance = Math.max(0, pageHeight - viewportHeight);
        double holds = HOLD_TOP_S + HOLD_BOTTOM_S;
        // Cada rampa anda metade do que andaria na velocidade cheia: as duas custam um RAMP_S a mais.
        double total = Math.clamp(holds + RAMP_S + distance / SPEED_PX_S, MIN_TOTAL_S, MAX_TOTAL_S);
        return new ScrollPlan(distance, total - holds, (int) Math.round(total * FPS));
    }

    public int frameCount() {
        return frames;
    }

    public long durationMillis() {
        return Math.round(frames * 1000.0 / FPS);
    }

    public int distance() {
        return distance;
    }

    /**
     * Posição de rolagem (px CSS) do quadro. Arredonda para 1/3 de px: com
     * deviceScaleFactor 3, é a menor unidade que muda um pixel do quadro.
     */
    public double scrollYAt(int frame) {
        double t = (double) frame / FPS;
        double y;
        if (t <= HOLD_TOP_S) {
            y = 0;
        } else if (t >= HOLD_TOP_S + scrollSeconds) {
            y = distance;
        } else {
            y = distance * progress(t - HOLD_TOP_S);
        }
        return Math.round(y * 3) / 3.0;
    }

    /** Quanto da página já passou (0 a 1) depois de s segundos rolando: acelera, anda reto e freia. */
    private double progress(double s) {
        double cruise = 1 / (scrollSeconds - RAMP_S);
        if (s < RAMP_S) {
            return cruise * s * s / (2 * RAMP_S);
        }
        double left = scrollSeconds - s;
        if (left < RAMP_S) {
            return 1 - cruise * left * left / (2 * RAMP_S);
        }
        return cruise * (s - RAMP_S / 2);
    }
}
