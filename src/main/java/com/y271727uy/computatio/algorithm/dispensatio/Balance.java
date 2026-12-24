package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;
import com.y271727uy.computatio.algorithm.implicatio.ForwardReach;
import com.y271727uy.computatio.algorithm.linear.SimplexSolver;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The linear program behind a problem: nothing may be used beyond what is in stock and what is yielded, and what is
 * required is left over. It knows nothing of whole numbers or of the order of executions.
 */
final class Balance {
    private final Model<?, ?> model;
    private final PlannerAmount[] required;
    /** Amounts are divided by this. */
    final double unit;
    final SimplexSolver linear;
    /** By node, -1 for those that do not matter. */
    private final int[] rowOf;
    /** First of the columns which split each input between its options, or -1. */
    final int[][] splits;
    private final int[][] splitRows;
    private final List<Integer> usable;
    // By process, the row that limits its executions from above, followed by the one from below. Null without such rows.
    private final int[] boundRows;
    private final boolean[] bounded;
    // Stands for no limit. Proofs may not rely on it.
    private static final double UNBOUNDED = 1e7;
    final double[] limits;
    private final BigInteger[] wholeLimits;
    /** Options that cannot be had. */
    private final boolean[] hidden;
    static final int BITS = 192;

    /** One row per node, one per input with a choice; one column per process, one per option of such an input. */
    Balance(Model<?, ?> model, ForwardReach<Integer, Integer> reach, List<Integer> usable, PlannerAmount[] required,
            List<Integer> targets, double unit, boolean costs) { this(model, reach, usable, required, targets, unit, costs, false); }

    /** With {@code bounding}, executions can be limited later on. */
    Balance(Model<?, ?> model, ForwardReach<Integer, Integer> reach, List<Integer> usable, PlannerAmount[] required,
            List<Integer> targets, double unit, boolean costs, boolean bounding) {
        this.usable = usable;
        boundRows = bounding ? new int[usable.size()] : null;
        bounded = new boolean[usable.size()];
        this.model = model;
        this.required = required;
        this.unit = unit;
        rowOf = new int[model.nodes.size()];
        Arrays.fill(rowOf, -1);
        hidden = new boolean[rowOf.length];
        var bounds = new ArrayList<Double>();
        long least = Long.MAX_VALUE;
        for (int target : targets) row(target, bounds);
        for (int p : usable) {
            var process = model.processes.get(p);
            for (int[] options : process.options()) for (int option : options) {
                if (!reach.contains(option)) hidden[option] = true;
                else if (rowOf[option] < 0) row(option, bounds);
            }
            for (int output : process.outputs()) row(output, bounds);
            if (process.cost() > 0) least = Math.min(least, process.cost());
        }
        double detour = least == Long.MAX_VALUE ? 1 : 1e-4 * least;
        var rows = new ArrayList<int[]>();
        var amounts = new ArrayList<double[]>();
        var extraRows = new ArrayList<int[]>();
        var extraAmounts = new ArrayList<double[]>();
        splits = new int[usable.size()][];
        splitRows = new int[usable.size()][];
        for (int j = 0; j < usable.size(); j++) {
            var process = model.processes.get(usable.get(j));
            int[] at = new int[process.outputs().length + process.needs().length + 2];
            double[] sums = new double[at.length];
            int size = 0;
            for (int o = 0; o < process.outputs().length; o++) size = add(at, sums, size, rowOf[process.outputs()[o]], -process.yielded(o));
            splits[j] = new int[process.needs().length];
            splitRows[j] = new int[process.needs().length];
            for (int s = 0; s < process.needs().length; s++) {
                double need = process.need(s);
                int[] options = process.options()[s];
                splits[j][s] = -1;
                if (options.length == 1) {
                    size = add(at, sums, size, rowOf[options[0]], need);
                    continue;
                }
                int row = bounds.size();
                bounds.add(0.0);
                size = add(at, sums, size, row, need);
                splits[j][s] = usable.size() + extraRows.size();
                splitRows[j][s] = row;
                for (int option : options) if (rowOf[option] >= 0 && reach.contains(option)) {
                    extraRows.add(new int[]{rowOf[option], row});
                    extraAmounts.add(new double[]{1, -1});
                }
            }
            if (bounding) {
                boundRows[j] = bounds.size();
                size = add(at, sums, size, bounds.size(), 1);
                bounds.add(UNBOUNDED);
                size = add(at, sums, size, bounds.size(), -1);
                bounds.add(0.0);
            }
            int kept = 0;
            for (int k = 0; k < size; k++) if (sums[k] != 0) {
                at[kept] = at[k];
                sums[kept++] = sums[k];
            }
            rows.add(Arrays.copyOf(at, kept));
            amounts.add(Arrays.copyOf(sums, kept));
        }
        rows.addAll(extraRows);
        amounts.addAll(extraAmounts);
        limits = bounds.stream().mapToDouble(Double::doubleValue).toArray();
        wholeLimits = new BigInteger[limits.length];
        Arrays.fill(wholeLimits, BigInteger.ZERO);
        for (int n = 0; n < rowOf.length; n++) if (rowOf[n] >= 0) wholeLimits[rowOf[n]] = model.stock[n].subtract(required[n]).toBigInteger();
        if (bounding) for (int row : boundRows) wholeLimits[row] = whole(UNBOUNDED);
        double[] worth = new double[rows.size()];
        for (int j = 0; j < usable.size(); j++) worth[j] = costs ? -Math.max(detour, model.processes.get(usable.get(j)).cost()) : 0;
        var kinds = new SimplexSolver.Kind[limits.length];
        Arrays.fill(kinds, SimplexSolver.Kind.AT_MOST);
        linear = new SimplexSolver(kinds, limits, worth, rows.toArray(int[][]::new), amounts.toArray(double[][]::new));
    }

    private void row(int node, List<Double> bounds) {
        if (rowOf[node] >= 0) return;
        rowOf[node] = bounds.size();
        bounds.add(Model.about(model.stock[node].subtract(required[node])) / unit);
    }

    private static int add(int[] at, double[] sums, int size, int row, double amount) {
        int k = 0;
        while (k < size && at[k] != row) k++;
        at[k] = row;
        sums[k] += amount;
        return Math.max(size, k + 1);
    }

    /** Starts from single executions: {@code made[j]} is what process j is executed for, or -1, and {@code taken[j]} the option of each input. */
    void suggest(int[] made, int[][] taken) {
        for (int j = 0; j < made.length; j++) {
            if (made[j] < 0 || rowOf[made[j]] < 0) continue;
            linear.suggest(rowOf[made[j]], j);
            for (int s = 0; s < splits[j].length; s++) if (splits[j][s] >= 0) linear.suggest(splitRows[j][s], splits[j][s] + taken[j][s]);
        }
    }

    /** Limits the executions of the process at this index from above or from below; null for no limit. */
    void bound(int j, boolean most, BigInteger times) {
        int row = boundRows[j] + (most ? 0 : 1);
        if (most) bounded[j] = times != null;
        double limit = times == null ? most ? UNBOUNDED : 0 : (most ? 1 : -1) * Model.about(PlannerAmount.of(times)) / unit;
        wholeLimits[row] = times == null ? whole(most ? UNBOUNDED : 0) : most ? times : times.negate();
        limits[row] = limit;
        linear.limit(row, limit);
    }

    private BigInteger whole(double limit) { return Model.whole(limit * unit); }

    /** Once infeasible: whether that holds in whole numbers too, taking all limits into account. */
    boolean proven() {
        for (int bits = 256; bits <= 1024; bits *= 4) {
            var rows = linear.wholePrices(bits);
            if (rows != null && proves(rows)) return true;
        }
        return false;
    }

    /** Whether the rows add up to something that no executions can satisfy. */
    private boolean proves(BigInteger[] rows) {
        var sum = BigInteger.ZERO;
        for (int i = 0; i < rows.length; i++) {
            if (rows[i].signum() < 0) return false;
            sum = sum.add(rows[i].multiply(wholeLimits[i]));
        }
        if (sum.signum() >= 0) return false;
        for (int j = 0; j < usable.size(); j++) {
            var process = model.processes.get(usable.get(j));
            var used = BigInteger.ZERO;
            for (int o = 0; o < process.outputs().length; o++) used = used.subtract(rows[rowOf[process.outputs()[o]]].multiply(process.yields()[o].toBigInteger()));
            for (int s = 0; s < process.needs().length; s++) {
                int[] options = process.options()[s];
                int row = splits[j][s] < 0 ? rowOf[options[0]] : splitRows[j][s];
                used = used.add(rows[row].multiply(process.needs()[s].toBigInteger()));
                if (splits[j][s] >= 0) for (int option : options) {
                    if (!hidden[option] && rows[rowOf[option]].compareTo(rows[row]) < 0) return false;
                }
            }
            if (boundRows != null) {
                if (!bounded[j] && rows[boundRows[j]].signum() != 0) return false;
                used = used.add(rows[boundRows[j]]).subtract(rows[boundRows[j] + 1]);
            }
            if (used.signum() < 0) return false;
        }
        return true;
    }

    /** Asks for more of a node to be left over, or for less. */
    void require(int node, PlannerAmount more) {
        int row = rowOf[node];
        limits[row] -= Model.about(more) / unit;
        linear.limit(row, limits[row]);
        wholeLimits[row] = wholeLimits[row].subtract(more.toBigInteger());
    }

    /** Null if there are none. */
    double[] prices() {
        if (linear.prices() == null) return null;
        double[] rows = linear.prices(), result = new double[model.nodes.size()];
        for (int n = 0; n < result.length; n++) if (rowOf[n] >= 0) result[n] = rows[rowOf[n]];
        // What cannot be had must not look free.
        double most = 0;
        for (double price : result) most = Math.max(most, price);
        for (int n = 0; n < result.length; n++) if (hidden[n]) result[n] = most;
        return result;
    }

    /** Executions of each process, then what each input takes from its options, in units of 2^-BITS and correct at any size. Null if that fails. */
    BigInteger[] exactly() { return linear.refine(wholeLimits, BITS); }

    /** Whole weights which should show that there is no solution, or null. */
    PlannerAmount[] wholePrices(int bits) {
        var rows = linear.wholePrices(bits);
        if (rows == null) return null;
        var result = new PlannerAmount[model.nodes.size()];
        Arrays.fill(result, PlannerAmount.ZERO);
        var most = PlannerAmount.ZERO;
        for (int n = 0; n < result.length; n++) if (rowOf[n] >= 0) {
            if (rows[rowOf[n]].signum() < 0) return null;
            result[n] = PlannerAmount.of(rows[rowOf[n]]);
            most = most.max(result[n]);
        }
        for (int n = 0; n < result.length; n++) if (hidden[n]) result[n] = most;
        return result;
    }
}
