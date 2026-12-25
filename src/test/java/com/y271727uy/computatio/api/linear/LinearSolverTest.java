package com.y271727uy.computatio.api.linear;

import static org.junit.jupiter.api.Assertions.*;

import com.y271727uy.computatio.api.linear.LinearSolver.Status;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Random;
import org.junit.jupiter.api.Test;

class LinearSolverTest {
    /** Kinds are 0 for at most, 1 for at least and 2 for exactly. */
    private record Problem(int[] kinds, double[] limits, double[][] amounts, double[] worths, boolean[] banned) {
        LinearSolver solver() {
            var program = new LinearProgram();
            for (int i = 0; i < kinds.length; i++) {
                if (kinds[i] == 0) program.atMost(limits[i]);
                else if (kinds[i] == 1) program.atLeast(limits[i]);
                else program.exactly(limits[i]);
            }
            int[] rows = new int[kinds.length];
            Arrays.setAll(rows, i -> i);
            for (int j = 0; j < worths.length; j++) program.column(worths[j], rows, amounts[j]);
            var solver = program.solver();
            for (int j = 0; j < banned.length; j++) if (banned[j]) solver.ban(j);
            return solver;
        }

        static Problem random(Random random) {
            int rows = random.nextInt(7), columns = 1 + random.nextInt(7);
            var problem = new Problem(new int[rows], new double[rows], new double[columns][rows], new double[columns], new boolean[columns]);
            for (int i = 0; i < rows; i++) {
                problem.kinds[i] = Math.max(0, random.nextInt(5) - 2);
                problem.limits[i] = random.nextInt(3) == 0 ? 0 : random.nextInt(21) - 6;
            }
            for (int j = 0; j < columns; j++) {
                problem.worths[j] = random.nextInt(11) - 5;
                for (int i = 0; i < rows; i++) if (random.nextInt(2) == 0) problem.amounts[j][i] = random.nextInt(9) - 3;
            }
            return problem;
        }

        private void checkSigns(double[] prices) {
            for (int i = 0; i < kinds.length; i++) if (kinds[i] != 2) assertTrue(kinds[i] == 0 ? prices[i] >= 0 : prices[i] <= 0);
        }

        private double dot(double[] a, double[] b) {
            double sum = 0;
            for (int i = 0; i < a.length; i++) sum += a[i] * b[i];
            return sum;
        }

        /** Every verdict comes with its own proof. Returns the best worth. */
        double check(LinearSolver solver) {
            if (solver.status() == Status.OPTIMAL) {
                double[] x = solver.values(), y = solver.prices();
                for (int j = 0; j < x.length; j++) assertTrue(x[j] >= 0 && (!banned[j] || x[j] == 0));
                for (int i = 0; i < kinds.length; i++) {
                    double total = 0;
                    for (int j = 0; j < x.length; j++) total += amounts[j][i] * x[j];
                    if (kinds[i] != 1) assertTrue(total <= limits[i] + 1e-5);
                    if (kinds[i] != 0) assertTrue(total >= limits[i] - 1e-5);
                }
                checkSigns(y);
                for (int j = 0; j < x.length; j++) if (!banned[j]) assertTrue(dot(amounts[j], y) >= worths[j] - 1e-5);
                assertEquals(dot(limits, y), dot(worths, x), 1e-4);
                return dot(worths, x);
            }
            if (solver.status() == Status.INFEASIBLE) {
                double[] y = solver.infeasibility();
                checkSigns(y);
                assertTrue(dot(limits, y) < 0);
                for (int j = 0; j < amounts.length; j++) if (!banned[j]) assertTrue(dot(amounts[j], y) >= -1e-6);
                return Double.NaN;
            }
            assertEquals(Status.UNBOUNDED, solver.status());
            // There is a solution, and no prices could bound the worth: a direction gains without using anything up.
            assertEquals(Status.OPTIMAL, new Problem(kinds, limits, amounts, new double[worths.length], banned).solver().solve());
            int rows = kinds.length;
            var program = new LinearProgram();
            for (int kind : kinds) if (kind == 0) program.atMost(0); else if (kind == 1) program.atLeast(0); else program.exactly(0);
            program.atMost(1);
            int[] at = new int[rows + 1];
            Arrays.setAll(at, i -> i);
            for (int j = 0; j < worths.length; j++) if (!banned[j]) {
                double[] column = Arrays.copyOf(amounts[j], rows + 1);
                column[rows] = 1;
                program.column(worths[j], at, column);
            }
            var direction = program.solver();
            assertEquals(Status.OPTIMAL, direction.solve());
            assertTrue(direction.prices()[rows] > 1e-6);
            return Double.POSITIVE_INFINITY;
        }
    }

    @Test
    void everyVerdictIsProven() {
        var random = new Random(1947);
        var seen = new EnumMap<Status, Integer>(Status.class);
        for (int sample = 0; sample < 50_000; sample++) {
            var problem = Problem.random(random);
            var solver = problem.solver();
            seen.merge(solver.solve(), 1, Integer::sum);
            problem.check(solver);
        }
        assertEquals(3, seen.size(), seen.toString());
        seen.values().forEach(count -> assertTrue(count > 1000));
    }

    @Test
    void changesGiveTheSameResultAsStartingOver() {
        var random = new Random(1954);
        for (int sample = 0; sample < 10_000; sample++) {
            var problem = Problem.random(random);
            var solver = problem.solver();
            solver.solve();
            for (int change = 0; change < 6; change++) {
                int column = random.nextInt(problem.worths.length);
                switch (random.nextInt(4)) {
                    case 0 -> {
                        if (problem.limits.length == 0) continue;
                        int row = random.nextInt(problem.limits.length);
                        problem.limits[row] += random.nextInt(9) - 4;
                        solver.limit(row, problem.limits[row]);
                    }
                    case 1 -> {
                        problem.banned[column] = true;
                        solver.ban(column);
                    }
                    case 2 -> {
                        problem.banned[column] = false;
                        solver.allow(column);
                    }
                    default -> {
                        problem.worths[column] = random.nextInt(11) - 5;
                        solver.worth(problem.worths);
                    }
                }
                if (random.nextInt(4) == 0) continue;
                var fresh = problem.solver();
                assertEquals(fresh.solve(), solver.solve());
                assertEquals(problem.check(fresh), problem.check(solver), 1e-4);
            }
        }
    }

    @Test
    void sharesScarceMaterialBetweenRoutes() {
        var program = new LinearProgram();
        int wood = program.atMost(6), stone = program.atMost(6), wanted = program.atLeast(10);
        // Two per wood, or one per stone.
        int cheap = program.column(-1, new int[]{wood, wanted}, new double[]{1, 2});
        int dear = program.column(-1, new int[]{stone, wanted}, new double[]{1, 1});
        var solver = program.solver();
        assertThrows(IllegalStateException.class, solver::values);
        assertEquals(Status.OPTIMAL, solver.solve());
        assertEquals(5, solver.values()[cheap], 1e-6);
        solver.limit(wood, 3);
        assertEquals(Status.OPTIMAL, solver.solve());
        assertEquals(3, solver.values()[cheap], 1e-6);
        assertEquals(4, solver.values()[dear], 1e-6);
        // One more wood saves two stone recipes at the price of one other.
        assertArrayEquals(new double[]{1, 0, -1}, solver.prices(), 1e-6);
        solver.ban(cheap);
        assertEquals(Status.INFEASIBLE, solver.solve());
        solver.allow(cheap);
        assertEquals(Status.OPTIMAL, solver.solve());
    }

    @Test
    void largeNetworksWithUnevenAmounts() {
        var random = new Random(8);
        for (int sample = 0; sample < 5; sample++) {
            // Layers of materials, each made from the one below in several ways.
            int layers = 12, width = 40;
            var program = new LinearProgram();
            for (int i = 0; i < layers * width; i++) program.atMost(i < width ? 1e6 : 0);
            int order = program.atMost(1);
            program.column(1, new int[]{(layers - 1) * width, order}, new double[]{1, 1});
            for (int l = 1; l < layers; l++) for (int i = 0; i < width * 3; i++) {
                int below = (l - 1) * width;
                program.column(-1e-9, new int[]{l * width + i % width, below + random.nextInt(width), below + random.nextInt(width)},
                    new double[]{-1 - random.nextInt(4), 1 + random.nextInt(1000), 1});
            }
            var solver = program.solver();
            assertEquals(Status.OPTIMAL, solver.solve());
        }
    }

    @Test
    void changesContinueFromTheLastResult() {
        long first = 0, later = 0;
        var random = new Random(12);
        for (int sample = 0; sample < 30; sample++) {
            // Layers of materials, each made from the one below in three ways. The stock fits one mix of them.
            int layers = 5, width = 30;
            var program = new LinearProgram();
            double[] needed = new double[width];
            Arrays.fill(needed, 0, 10, 1);
            var rows = new ArrayList<int[]>();
            var amounts = new ArrayList<double[]>();
            for (int l = 0; l < layers; l++) {
                double[] below = new double[width];
                for (int i = 0; i < width; i++) for (int route = 0; route < 3; route++) {
                    int a = random.nextInt(width), b = (a + 1 + random.nextInt(width - 1)) % width;
                    int uses = 1 + random.nextInt(3), yield = 1 + random.nextInt(3);
                    rows.add(new int[]{l * width + i, (l + 1) * width + a, (l + 1) * width + b});
                    amounts.add(new double[]{-yield, uses, 1});
                    below[a] += needed[i] / 3 / yield * uses;
                    below[b] += needed[i] / 3 / yield;
                }
                needed = below;
            }
            int stock = layers * width;
            for (int i = 0; i < stock; i++) program.atMost(0);
            for (int i = 0; i < width; i++) program.atMost(needed[i] * 1.0001);
            int ordered = program.exactly(1), spared = program.atMost(1);
            int[] tops = new int[11];
            double[] ones = new double[11];
            Arrays.fill(ones, 1);
            for (int i = 0; i < 10; i++) tops[i] = i;
            tops[10] = ordered;
            program.column(0, tops, ones);
            for (int k = 0; k < rows.size(); k++) program.column(0, rows.get(k), amounts.get(k));
            // One column takes a little of everything.
            int[] all = new int[stock + width + 1];
            double[] little = new double[all.length];
            for (int i = 0; i < stock + width; i++) {
                all[i] = i;
                little[i] = (1 + random.nextInt(9)) * 1e-5;
            }
            all[stock + width] = spared;
            little[stock + width] = 1;
            int spare = program.column(0, all, little);

            var solver = program.solver();
            assertEquals(Status.OPTIMAL, solver.solve());
            long before = solver.effort();
            first += before;
            double[] worths = new double[program.columnCount()];
            Arrays.fill(worths, -1e-4);
            worths[0] = 0;
            worths[spare] = 1;
            solver.worth(worths);
            assertEquals(Status.OPTIMAL, solver.solve());
            later += solver.effort() - before;
        }
        // Losing track of the solution on the way takes far more, or ends without a result.
        assertTrue(later < 3 * first, first + " then " + later);
    }

    @Test
    void lastSolutionStaysWhileItKeepsTheLimits() {
        var program = new LinearProgram();
        int wood = program.atMost(6), stone = program.atMost(4);
        int table = program.column(1, new int[]{wood}, new double[]{1}), wall = program.column(0, new int[]{stone}, new double[]{1});
        var solver = program.solver();
        assertFalse(solver.hasValues());
        solver.solve();
        solver.worth(new double[]{0, 1});
        assertEquals(Status.RUNNING, solver.status());
        assertEquals(6, solver.values()[table], 1e-6);
        assertThrows(IllegalStateException.class, solver::prices);
        solver.worth(new double[]{0, 2});
        assertEquals(6, solver.values()[table], 1e-6);
        solver.solve();
        assertEquals(4, solver.values()[wall], 1e-6);
        solver.limit(stone, 1);
        assertFalse(solver.hasValues());
        solver.solve();
        solver.ban(wall);
        assertFalse(solver.hasValues());
        assertThrows(IllegalStateException.class, solver::values);
        solver.solve();
        solver.allow(wall);
        assertEquals(0, solver.values()[wall], 1e-6);
    }

    @Test
    void infiniteLimitsAreNone() {
        double endless = Double.POSITIVE_INFINITY;
        var program = new LinearProgram();
        int wood = program.atMost(endless), chairs = program.atMost(3), work = program.atLeast(-endless);
        program.column(1, new int[]{wood, chairs, work}, new double[]{5, 1, -1});
        var solver = program.solver();
        assertEquals(Status.OPTIMAL, solver.solve());
        assertEquals(3, solver.values()[0], 1e-6);
        solver.limit(wood, 5);
        assertEquals(Status.OPTIMAL, solver.solve());
        assertEquals(1, solver.values()[0], 1e-6);
        solver.limit(wood, endless);
        assertEquals(Status.OPTIMAL, solver.solve());
        assertEquals(3, solver.values()[0], 1e-6);
        // Limits that nothing could keep are mistakes.
        assertThrows(IllegalArgumentException.class, () -> solver.limit(wood, -endless));
        assertThrows(IllegalArgumentException.class, () -> program.atLeast(endless));
        assertThrows(IllegalArgumentException.class, () -> program.exactly(endless));
        assertEquals(3, solver.values()[0], 1e-6);
    }

    @Test
    void rejectsNonsense() {
        var program = new LinearProgram();
        assertThrows(IllegalArgumentException.class, () -> program.atMost(Double.NaN));
        assertEquals(0, program.rowCount());
        assertThrows(IndexOutOfBoundsException.class, () -> program.column(1, new int[]{0}, new double[]{1}));
        int row = program.atMost(4);
        program.column(1, new int[]{row, row}, new double[]{3, -1});
        var solver = program.solver();
        assertEquals(Status.OPTIMAL, solver.solve());
        assertEquals(2, solver.values()[0], 1e-9);
    }
}
