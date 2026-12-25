package com.y271727uy.computatio.api;

import static org.junit.jupiter.api.Assertions.*;

import com.y271727uy.computatio.api.dispensatio.Dispensatio;
import com.y271727uy.computatio.api.dispensatio.Limits;
import com.y271727uy.computatio.api.dispensatio.Solver;
import com.y271727uy.computatio.api.dispensatio.Strategy;
import com.y271727uy.computatio.api.implicatio.Exploration;
import com.y271727uy.computatio.api.implicatio.Implicatio;
import com.y271727uy.computatio.api.linear.LinearProgram;
import com.y271727uy.computatio.api.linear.LinearSolver;
import com.y271727uy.computatio.api.spatial.SpatialIndex3i;
import com.y271727uy.computatio.api.spatial.SpatialSearch3i;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The examples in the documentation, and some of what it says about them. */
class DocumentedExamplesTest {
    private static Dispensatio.Builder<String, String> sawing() {
        var builder = Dispensatio.<String, String>problem().stock("log", 3).stock("saw", 1).demand("plank", 10);
        return builder.process("sawing", 1).input(1, "log").input(1, "saw").output("saw", 1).output("plank", 4).add();
    }

    @Test
    void plansCanBeCarriedOutAsShown() {
        for (var strategy : Strategy.values()) {
            var solver = sawing().build().solver(strategy);
            assertEquals(Solver.Status.SOLVED, solver.solve());
            var plan = solver.plan();
            var have = new HashMap<>(Map.of("log", 3L, "saw", 1L));
            for (var round : plan.rounds())
                for (var lap = BigInteger.ZERO; lap.compareTo(round.times()) < 0; lap = lap.add(BigInteger.ONE))
                    for (var step : round.steps()) {
                        for (var used : step.used()) used.forEach((node, amount) ->
                            assertTrue(have.merge(node, -amount.longValueExact(), Long::sum) >= 0, node));
                        have.merge("saw", step.times().longValueExact(), Long::sum);
                        have.merge("plank", 4 * step.times().longValueExact(), Long::sum);
                    }
            assertEquals(12, have.get("plank"));
            assertEquals(BigInteger.valueOf(3), plan.cost());
            assertEquals(BigInteger.valueOf(12), plan.remaining().get("plank"));
        }
    }

    @Test
    void demandsIncludeTheStock() {
        var solver = sawing().stock("plank", 10).build().solver();
        assertEquals(Solver.Status.SOLVED, solver.solve());
        assertTrue(solver.plan().rounds().isEmpty());
    }

    @Test
    void whatOnlyIsAnInputIsUsedUp() {
        var builder = Dispensatio.<String, String>problem().stock("log", 3).stock("saw", 1).demand("plank", 10);
        builder.process("sawing", 1).input(1, "log").input(1, "saw").output("plank", 4).add();
        var solver = builder.build().solver();
        assertEquals(Solver.Status.IMPOSSIBLE, solver.solve());
        assertEquals(Map.of("saw", BigInteger.TWO), solver.shortage().orElseThrow());
    }

    /** Low limits may cost the answer, but never make it wrong. */
    @Test
    void lowLimitsAreNeverWrong() {
        for (int effort = 0; effort < 2_000; effort += 20) {
            assertNotEquals(Solver.Status.IMPOSSIBLE, sawing().build().solver(new Limits(effort, 0)).solve());
            assertNotEquals(Solver.Status.SOLVED, sawing().stock("log", 2).build().solver(new Limits(effort, 0)).solve());
        }
    }

    @Test
    void implicatio() {
        var builder = Implicatio.<String, String>builder();
        builder.edge("smelting", List.of(List.of("ore"), List.of("coal", "charcoal")), List.of("ingot"));
        var graph = builder.build();
        assertTrue(graph.reach(List.of("ore", "coal")).contains("ingot"));
        assertEquals(7, graph.prices(Map.of("ore", 5.0, "coal", 1.0), (edge, in, out) -> 1 + Arrays.stream(in).sum())
            .price("ingot").orElseThrow());
    }

    @Test
    void exploration() {
        var makers = Map.of("c", "b", "b", "a");
        var exploration = new Exploration<String, String>(List.of("c"), (node, sink) -> {
            if (makers.containsKey(node)) sink.edge(makers.get(node), List.of(List.of(makers.get(node))), List.of(node));
        });
        var stock = Set.of("a");
        while (exploration.answer("c", stock) == Exploration.Answer.UNKNOWN && !exploration.expand(1)) { }
        assertEquals(Exploration.Answer.REACHABLE, exploration.answer("c", stock));
    }

    @Test
    void linear() {
        var program = new LinearProgram();
        int wood = program.atMost(100), hours = program.atMost(40);
        program.column(3, new int[]{wood, hours}, new double[]{5, 1});
        program.column(8, new int[]{wood, hours}, new double[]{10, 4});
        var solver = program.solver();
        assertEquals(LinearSolver.Status.OPTIMAL, solver.solve());
        assertArrayEquals(new double[]{0, 10}, solver.values(), 1e-9);
    }

    @Test
    void spatial() {
        var index = new SpatialIndex3i<String>();
        index.put(0, 0, 0, "table");
        index.put(1, 0, 0, "counter");
        index.put(1, 2, 0, "cabinet");
        var snap = index.snapshot();
        assertEquals("table", snap.nearest(0, 0, 0).value());

        var result = SpatialSearch3i.traverse(index, 0, 0, 0, (x, y, z, value, sink) -> {
            SpatialSearch3i.emitCardinal6(x, y, z, sink);
            if ("counter".equals(value) && y <= Integer.MAX_VALUE - 2) {
                sink.accept(x, y + 2, z);
            }
        }, 4096);
        assertEquals(3, result.size());
        assertTrue(index.isValid(result.stamp()));
    }
}
