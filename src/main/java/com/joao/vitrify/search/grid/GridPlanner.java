package com.joao.vitrify.search.grid;

import java.util.ArrayList;
import java.util.List;

/**
 * Cobertura total da cidade (HANDOFF §4.2, fase 8): o Text Search devolve no máximo 60 lugares
 * por consulta, então a cidade vira uma grade de retângulos; a célula que devolver 60 é
 * dividida em 4 (quadtree, até 4 níveis) e o que se repetir entre células sai no place_id.
 * Sem banco nem rede — só a geometria.
 */
public final class GridPlanner {

    /** Lado alvo da célula inicial (km): a quadtree refina onde estiver cheio. */
    public static final double TARGET_CELL_KM = 8.0;
    /** No máximo 6 × 6 células iniciais (cidade muito grande: células maiores, a quadtree resolve). */
    public static final int MAX_PER_SIDE = 6;
    /** Até 4 divisões (célula de 8 km → 0,5 km no nível 4). */
    public static final int MAX_DEPTH = 4;
    /** O teto do Text Search: com isto, provavelmente há mais lugares na célula. */
    public static final int FULL_CELL = 60;

    private static final double EARTH_KM = 6371.0;

    /** Retângulo em graus (sul/oeste = "low", norte/leste = "high" do Places). */
    public record Bounds(double south, double west, double north, double east) {

        public Bounds {
            if (south > north || west > east) {
                throw new IllegalArgumentException("retângulo vazio ou cruzando o antimeridiano");
            }
        }

        public double heightKm() {
            return Math.toRadians(north - south) * EARTH_KM;
        }

        public double widthKm() {
            double midLat = Math.toRadians((north + south) / 2);
            return Math.toRadians(east - west) * EARTH_KM * Math.cos(midLat);
        }
    }

    /** Uma célula da busca: o retângulo e o nível na quadtree (0 = grade inicial). */
    public record Cell(Bounds bounds, int depth) {

        public boolean canSplit() {
            return depth < MAX_DEPTH;
        }
    }

    /** A grade inicial: n × m células de ~8 km (no mínimo 1, no máximo 6 por lado). */
    public static List<Cell> initialGrid(Bounds city) {
        int rows = perSide(city.heightKm());
        int cols = perSide(city.widthKm());
        double latStep = (city.north() - city.south()) / rows;
        double lngStep = (city.east() - city.west()) / cols;
        List<Cell> cells = new ArrayList<>(rows * cols);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                double south = city.south() + r * latStep;
                double west = city.west() + c * lngStep;
                // A última linha/coluna fecha exatamente na borda (sem frestas de arredondamento).
                double north = r == rows - 1 ? city.north() : south + latStep;
                double east = c == cols - 1 ? city.east() : west + lngStep;
                cells.add(new Cell(new Bounds(south, west, north, east), 0));
            }
        }
        return cells;
    }

    /** Os 4 quadrantes de uma célula cheia, um nível abaixo; juntos cobrem exatamente a célula. */
    public static List<Cell> split(Cell cell) {
        if (!cell.canSplit()) {
            return List.of();
        }
        Bounds b = cell.bounds();
        double midLat = (b.south() + b.north()) / 2;
        double midLng = (b.west() + b.east()) / 2;
        int depth = cell.depth() + 1;
        return List.of(
                new Cell(new Bounds(b.south(), b.west(), midLat, midLng), depth),
                new Cell(new Bounds(b.south(), midLng, midLat, b.east()), depth),
                new Cell(new Bounds(midLat, b.west(), b.north(), midLng), depth),
                new Cell(new Bounds(midLat, midLng, b.north(), b.east()), depth));
    }

    private static int perSide(double km) {
        return Math.clamp((int) Math.ceil(km / TARGET_CELL_KM), 1, MAX_PER_SIDE);
    }

    private GridPlanner() {
    }
}
