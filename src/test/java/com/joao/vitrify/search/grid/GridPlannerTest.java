package com.joao.vitrify.search.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.joao.vitrify.search.grid.GridPlanner.Bounds;
import com.joao.vitrify.search.grid.GridPlanner.Cell;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Geometria da busca em grade (HANDOFF §4.2, fase 8). */
class GridPlannerTest {

    /** ~15 × 15 km, como Maringá. */
    static final Bounds MARINGA = new Bounds(-23.50, -52.00, -23.36, -51.85);

    @Test
    void cidadeMediaViraGradeDe2x2ComCelulasDeUns8Km() {
        List<Cell> cells = GridPlanner.initialGrid(MARINGA);

        assertThat(MARINGA.heightKm()).isCloseTo(15.6, within(0.1));
        assertThat(MARINGA.widthKm()).isCloseTo(15.3, within(0.1));
        assertThat(cells).hasSize(4).allMatch(c -> c.depth() == 0);
        assertThat(cells.getFirst().bounds()).isEqualTo(new Bounds(-23.50, -52.00, -23.43, -51.925));
    }

    @Test
    void cidadePequenaEhUmaCelulaEMuitoGrandeParaEm6x6() {
        assertThat(GridPlanner.initialGrid(new Bounds(-23.42, -51.95, -23.40, -51.93))).hasSize(1);
        assertThat(GridPlanner.initialGrid(new Bounds(-24.5, -47.5, -23.0, -45.5))).hasSize(36);
    }

    @Test
    void aGradeCobreACidadeInteiraSemFrestas() {
        List<Cell> cells = GridPlanner.initialGrid(new Bounds(-23.6, -46.8, -23.4, -46.4));

        double area = cells.stream()
                .mapToDouble(c -> (c.bounds().north() - c.bounds().south()) * (c.bounds().east() - c.bounds().west()))
                .sum();
        assertThat(area).isCloseTo(0.2 * 0.4, within(1e-12));
        assertThat(cells).anyMatch(c -> c.bounds().north() == -23.4 && c.bounds().east() == -46.4);
    }

    @Test
    void celulaCheiaViraQuatroQuadrantesQueCobremExatamenteElaAte4Niveis() {
        Cell cell = GridPlanner.initialGrid(MARINGA).getFirst();

        List<Cell> children = GridPlanner.split(cell);

        assertThat(children).hasSize(4).allMatch(c -> c.depth() == 1);
        assertThat(children.stream().mapToDouble(c -> c.bounds().south()).min().orElseThrow()).isEqualTo(cell.bounds().south());
        assertThat(children.stream().mapToDouble(c -> c.bounds().east()).max().orElseThrow()).isEqualTo(cell.bounds().east());
        Cell deepest = new Cell(cell.bounds(), GridPlanner.MAX_DEPTH);
        assertThat(deepest.canSplit()).isFalse();
        assertThat(GridPlanner.split(deepest)).isEmpty();
    }

    @Test
    void retanguloInvalidoNaoPassa() {
        assertThatThrownBy(() -> new Bounds(-23.3, -52.0, -23.5, -51.8)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Bounds(-23.5, 179.0, -23.3, -179.0)).isInstanceOf(IllegalArgumentException.class);
    }
}
