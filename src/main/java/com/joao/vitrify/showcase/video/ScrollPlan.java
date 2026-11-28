package com.joao.vitrify.showcase.video;

/**
 * Roteiro do vídeo (HANDOFF §4.4.1): 1,0 s parado no topo → rolagem com easing cúbico
 * in-out a ~700 px CSS/s → 1,5 s parado no rodapé. Duração total limitada a 8–20 s:
 * página curta rola mais devagar, página comprida rola mais rápido.
 *
 * <p>Puro (sem navegador): dado o tamanho da página, diz a posição de rolagem de cada quadro.
 * Mesmo tamanho de página = mesmas posições = mesmo vídeo.
 */
public final class ScrollPlan {

    public static final int FPS = 60;
    static final double HOLD_TOP_S = 1.0;
    static final double HOLD_BOTTOM_S = 1.5;
    static final double SPEED_PX_S = 700;
    static final double MIN_TOTAL_S = 8;
    static final double MAX_TOTAL_S = 20;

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
        double total = Math.clamp(holds + distance / SPEED_PX_S, MIN_TOTAL_S, MAX_TOTAL_S);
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
            y = distance * easeInOutCubic((t - HOLD_TOP_S) / scrollSeconds);
        }
        return Math.round(y * 3) / 3.0;
    }

    static double easeInOutCubic(double p) {
        return p < 0.5 ? 4 * p * p * p : 1 - Math.pow(-2 * p + 2, 3) / 2;
    }
}
