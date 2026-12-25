package com.y271727uy.computatio.algorithm.linear;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Random;

/**
 * Revised simplex method in doubles for sparse problems: maximise {@code cost * x} for {@code x >= 0} within rows
 * that are bounded above, bounded below or fixed. Work is divided into single pivots, and a changed problem continues
 * from the last basis.
 *
 * <p>Solving goes through a slightly relaxed problem first, so that the many zero limits of typical problems do not
 * stall it, and then repairs the result for the real limits. Verdicts are checked against the given numbers.</p>
 */
public final class SimplexSolver {
    public enum Status { RUNNING, OPTIMAL, INFEASIBLE, UNBOUNDED, UNDECIDED }

    public enum Kind { AT_MOST, AT_LEAST, EXACTLY }

    private enum Phase { START, FEASIBLE, OPTIMIZE, REPAIR }

    private static final double EPSILON = 1e-9;
    private static final double SMALLEST_PIVOT = 1e-7;
    // Values may be off by this much while solving. The offsets are larger.
    private static final double SLACK = 1e-8;
    private static final double ACCEPTED = 1e-6;

    // Variables are the columns, then the unused rest of each row. A fixed variable has to be zero.
    private final int rows, columns;
    private final int[][] rowsOf;
    private final double[][] amountsOf;
    // The same columns in one piece, as every pivot reads them all: those of j are first[j] to first[j + 1].
    private final int[] first, at;
    private final double[] amounts;
    private final double[] rowScale, columnScale;
    private final double[] size;
    private final double[] objective, cost;
    private double costUnit;
    private final boolean[] fixed;
    private final double[] real, offset;
    private double[] bound;
    private final double[] value;
    // Used again and again instead of new ones for every pivot.
    private final double[] work, column, explained;
    private double[] cells, costs;
    private final SparseBasis basis;

    private Status status = Status.RUNNING;
    private Phase phase = Phase.START;
    // Whether the basis is worth repairing directly, because only limits changed since it was optimal.
    private boolean optimal;
    // Whether the basis still suits the limits, because at most the objective changed since it was optimal.
    private boolean usable;
    // Whether the relaxed problem has had its turn.
    private boolean relaxed;
    private long pivots, begun;
    private int repairs;
    private int stalled;
    private double[] values, prices;
    // What the basic variables have to be priced at to show that there is no solution.
    private int[] conflict;
    private Refinement refinement;

    /** Takes ownership of the arrays. A column may name a row only once. */
    public SimplexSolver(Kind[] kinds, double[] limits, double[] objective, int[][] rowsOf, double[][] amountsOf) {
        rows = kinds.length;
        columns = objective.length;
        this.rowsOf = rowsOf;
        this.amountsOf = amountsOf;
        this.objective = objective;
        rowScale = new double[rows];
        columnScale = new double[columns];
        scale(kinds);
        first = new int[columns + 1];
        for (int j = 0; j < columns; j++) first[j + 1] = first[j] + rowsOf[j].length;
        at = new int[first[columns]];
        amounts = new double[at.length];
        for (int j = 0; j < columns; j++) {
            System.arraycopy(rowsOf[j], 0, at, first[j], rowsOf[j].length);
            System.arraycopy(amountsOf[j], 0, amounts, first[j], rowsOf[j].length);
        }
        size = new double[columns];
        for (int j = 0; j < columns; j++) {
            double sum = 1;
            for (double amount : amountsOf[j]) sum += amount * amount;
            size[j] = Math.sqrt(sum);
        }
        cost = new double[columns];
        price();
        fixed = new boolean[columns + rows];
        real = new double[rows];
        value = new double[rows];
        work = new double[rows];
        column = new double[rows];
        explained = new double[rows];
        offset = new double[rows];
        var random = new Random(1);
        for (int i = 0; i < rows; i++) {
            real[i] = limits[i] * rowScale[i];
            fixed[columns + i] = kinds[i] == Kind.EXACTLY;
            if (!fixed[columns + i]) offset[i] = 1e-6 * (1 + random.nextDouble()) * Math.max(1, Math.min(Math.abs(real[i]), 1000));
        }
        basis = new SparseBasis(rows, rowsOf, amountsOf);
    }

    // Brings rows and columns to a similar size. Powers of two change no digits. Lower bounds are negated.
    private void scale(Kind[] kinds) {
        Arrays.fill(rowScale, 1);
        Arrays.fill(columnScale, 1);
        double[] low = new double[rows], high = new double[rows];
        for (int pass = 0; pass < 6; pass++) {
            Arrays.fill(low, Double.MAX_VALUE);
            Arrays.fill(high, 0);
            for (int j = 0; j < columns; j++) for (int k = 0; k < rowsOf[j].length; k++) {
                double each = Math.abs(amountsOf[j][k]) * columnScale[j];
                int row = rowsOf[j][k];
                low[row] = Math.min(low[row], each);
                high[row] = Math.max(high[row], each);
            }
            for (int i = 0; i < rows; i++) if (high[i] > 0) rowScale[i] = power(low[i], high[i]);
            for (int j = 0; j < columns; j++) {
                double least = Double.MAX_VALUE, most = 0;
                for (int k = 0; k < rowsOf[j].length; k++) {
                    double each = Math.abs(amountsOf[j][k]) * rowScale[rowsOf[j][k]];
                    least = Math.min(least, each);
                    most = Math.max(most, each);
                }
                if (most > 0) columnScale[j] = power(least, most);
            }
        }
        for (int i = 0; i < rows; i++) if (kinds[i] == Kind.AT_LEAST) rowScale[i] = -rowScale[i];
        for (int j = 0; j < columns; j++) for (int k = 0; k < rowsOf[j].length; k++) {
            amountsOf[j][k] *= columnScale[j] * rowScale[rowsOf[j][k]];
        }
    }

    private static double power(double low, double high) {
        return Math.scalb(1.0, (int) -Math.rint((Math.log(low) + Math.log(high)) / Math.log(4)));
    }

    private void price() {
        costUnit = 0;
        for (int j = 0; j < columns; j++) costUnit = Math.max(costUnit, Math.abs(objective[j] * columnScale[j]));
        if (costUnit == 0) costUnit = 1;
        for (int j = 0; j < columns; j++) cost[j] = objective[j] * columnScale[j] / costUnit;
    }

    public void limit(int row, double limit) {
        real[row] = limit * rowScale[row];
        resume(optimal, false);
    }

    public void objective(double[] changed) {
        System.arraycopy(changed, 0, objective, 0, columns);
        price();
        resume(false, usable);
    }

    /** A banned column stays at zero. */
    public void ban(int column, boolean banned) {
        if (fixed[column] == banned) return;
        fixed[column] = banned;
        resume(optimal && banned, usable && !(banned && basis.rowOf[column] >= 0));
    }

    /**
     * Before the first step: start where this column makes up for this row, instead of from zero. A good guess saves
     * most of the pivots and a bad one costs some, but neither changes what counts as a solution.
     */
    public void suggest(int row, int column) {
        if (basis.basic[row] < columns || basis.rowOf[column] >= 0) return;
        basis.rowOf[basis.basic[row]] = -1;
        basis.basic[row] = column;
        basis.rowOf[column] = row;
    }

    private void resume(boolean repairable, boolean suitable) {
        optimal = repairable;
        usable = suitable;
        status = Status.RUNNING;
        phase = Phase.START;
        values = null;
        prices = null;
        conflict = null;
    }

    public Status status() { return status; }

    /** Roughly how much was calculated so far. */
    public long effort() { return pivots * (rows + columns); }

    /** The solution once optimal. */
    public double[] values() { return values; }

    /** Row prices once optimal, or the certificate once infeasible. */
    public double[] prices() { return prices; }

    /** Once infeasible: the certificate in whole numbers without common divisor, or null if they cannot be told from {@code bits} digits. */
    public BigInteger[] wholePrices(int bits) {
        if (status != Status.INFEASIBLE || conflict == null) return null;
        var right = new BigInteger[rows];
        for (int i = 0; i < rows; i++) right[i] = BigInteger.valueOf(conflict[i]).shiftLeft(bits);
        var y = refinement().solveTransposed(right, bits);
        if (y == null) return null;
        for (int i = 0; i < rows; i++) y[i] = scaled(y[i], rowScale[i]);
        return Refinement.whole(y, bits);
    }

    /**
     * Once optimal: the solution for whole limits in units of 2^-bits, whatever their size. The given limits have to
     * be about proportional to those solved for. If digits lost there turn out to matter, a few more pivots follow,
     * which may also show that there is no solution. Null then, and if nothing can be said.
     */
    public BigInteger[] refine(BigInteger[] limits, int bits) {
        if (status != Status.OPTIMAL) return null;
        var right = new BigInteger[rows];
        for (int i = 0; i < rows; i++) right[i] = scaled(limits[i].shiftLeft(bits), rowScale[i]);
        var little = BigInteger.ONE.shiftLeft(bits / 2);
        for (int round = 0; round < 50; round++) {
            var x = refinement().solve(right, bits);
            if (x == null) return null;
            int leaving = -1;
            var most = little;
            for (int i = 0; i < rows; i++) {
                if ((x[i].signum() < 0 || fixed[basis.basic[i]]) && x[i].abs().compareTo(most) > 0) {
                    most = x[i].abs();
                    leaving = i;
                }
            }
            if (leaving < 0) {
                var result = new BigInteger[columns];
                for (int j = 0; j < columns; j++) {
                    result[j] = basis.rowOf[j] < 0 ? BigInteger.ZERO : scaled(x[basis.rowOf[j]].max(BigInteger.ZERO), columnScale[j]);
                }
                return result;
            }
            pivots++;
            int sign = x[leaving].signum();
            int entering = entering(leaving, sign);
            if (entering < 0) {
                conflict = new int[rows];
                conflict[leaving] = -sign;
                stop(Status.INFEASIBLE);
                return null;
            }
            double[] change = column(entering);
            basis.solve(change);
            if (Math.abs(change[leaving]) < SMALLEST_PIVOT) return null;
            basis.replace(leaving, entering, change);
            if (!basis.rebuild()) {
                stop(Status.UNDECIDED);
                return null;
            }
        }
        return null;
    }

    private Refinement refinement() {
        if (refinement == null) refinement = new Refinement(basis, rowsOf, amountsOf);
        return refinement;
    }

    // Scales are powers of two.
    private static BigInteger scaled(BigInteger value, double scale) {
        var result = value.shiftLeft(Math.getExponent(scale));
        return scale < 0 ? result.negate() : result;
    }

    /** One pivot at most. False once finished. */
    public boolean step() {
        if (status != Status.RUNNING) return false;
        if (phase == Phase.START) return start();
        if (++pivots - begun > 10L * (rows + columns) + 1000) return stop(Status.UNDECIDED);
        if (basis.full()) return refresh();
        if (phase == Phase.REPAIR) return repair();

        double[] y = explain();
        // After a long standstill, taking the first candidate rules out going round in circles (Bland).
        boolean first = stalled > rows + 50;
        int entering = -1;
        double best = 0;
        for (int j = 0; j < fixed.length; j++) {
            if (basis.rowOf[j] >= 0 || fixed[j]) continue;
            double gain = gain(j, y);
            if (gain <= EPSILON) continue;
            double score = j < columns ? gain / size[j] : gain;
            if (score > best) {
                best = score;
                entering = j;
                if (first) break;
            }
        }
        if (entering < 0) return settle(y);

        double[] change = column(entering);
        basis.solve(change);
        int leaving = leaving(change, first);
        if (leaving < 0) {
            if (basis.updates() > 0) return refresh();
            if (phase == Phase.FEASIBLE) return stop(Status.UNDECIDED);
            // The direction is real, but the point it starts from may only suit the relaxed limits.
            if (bound != real) return begin(real, Phase.FEASIBLE);
            return stop(Status.UNBOUNDED);
        }
        double amount = value[leaving] / change[leaving];
        // Values just below zero would step backwards.
        if (amount < 0) amount = 0;
        stalled = amount > 1e-12 ? 0 : stalled + 1;
        replace(leaving, entering, change, amount);
        return true;
    }

    private boolean start() {
        begun = pivots;
        relaxed = false;
        boolean suitable = usable;
        usable = false;
        if (optimal) return begin(real, Phase.REPAIR);
        return suitable ? loosen() : relax();
    }

    // Raises every basic variable a little, so that the last solution stays one and yet nothing stalls.
    private boolean loosen() {
        if (!begin(real, Phase.OPTIMIZE)) return false;
        if (phase != Phase.OPTIMIZE) return relax();
        double[] wider = real.clone();
        var random = new Random(1);
        for (int i = 0; i < rows; i++) {
            if (fixed[basis.basic[i]]) continue;
            raise(wider, i, 1e-6 * (1 + random.nextDouble()) * Math.max(1, Math.min(Math.abs(value[i]), 1000)));
        }
        return begin(wider, Phase.OPTIMIZE);
    }

    // Changes the limits so that the basic variable of this row grows by this much, and nothing else changes.
    private void raise(double[] limits, int row, double by) {
        int variable = basis.basic[row];
        if (variable >= columns) limits[variable - columns] += by;
        else for (int k = first[variable]; k < first[variable + 1]; k++) limits[at[k]] += by * amounts[k];
    }

    private boolean relax() {
        relaxed = true;
        double[] wider = real.clone();
        for (int i = 0; i < rows; i++) wider[i] += offset[i];
        return begin(wider, Phase.FEASIBLE);
    }

    private boolean begin(double[] limits, Phase next) {
        bound = limits;
        phase = next;
        repairs = 0;
        stalled = 0;
        return refresh();
    }

    // Starts again from the original numbers, dropping accumulated errors.
    private boolean refresh() {
        if (!basis.rebuild()) return stop(Status.UNDECIDED);
        System.arraycopy(bound, 0, value, 0, rows);
        basis.solve(value);
        if (phase == Phase.OPTIMIZE && !feasible()) {
            if (bound == real) phase = Phase.FEASIBLE;
            // The limits are not the real ones anyway, so give way a little more instead of starting over.
            else for (int i = 0; i < rows; i++) if (violation(i) != 0) {
                double wanted = fixed[basis.basic[i]] ? 0 : 1e-6;
                raise(bound, i, wanted - value[i]);
                value[i] = wanted;
            }
        }
        return true;
    }

    private boolean stop(Status verdict) {
        status = verdict;
        optimal = usable = verdict == Status.OPTIMAL;
        return false;
    }

    /** -1 if the basic variable of this row has to grow, 1 if it has to shrink, 0 if it is fine. */
    private int violation(int row) {
        return value[row] < -SLACK ? -1 : fixed[basis.basic[row]] && value[row] > SLACK ? 1 : 0;
    }

    private boolean feasible() {
        for (int i = 0; i < rows; i++) if (violation(i) != 0) return false;
        return true;
    }

    /** Nothing can enter any more. */
    private boolean settle(double[] y) {
        // Decide on fresh numbers only.
        if (basis.updates() > 0) return refresh();
        if (phase == Phase.FEASIBLE) {
            if (!feasible()) {
                conflict = new int[rows];
                for (int i = 0; i < rows; i++) conflict[i] = -violation(i);
                return stop(impossible(y) ? Status.INFEASIBLE : Status.UNDECIDED);
            }
            phase = Phase.OPTIMIZE;
            stalled = 0;
            return true;
        }
        if (bound != real) return begin(real, Phase.REPAIR);
        return stop(accept(y) ? Status.OPTIMAL : Status.UNDECIDED);
    }

    private int leaving(double[] change, boolean first) {
        // Among the rows that run out first, give or take a little, divide by the largest entry.
        double nearest = Double.MAX_VALUE;
        boolean blocked = false;
        for (int i = 0; i < rows; i++) if (blocks(i, change[i])) {
            blocked = true;
            nearest = Math.min(nearest, (Math.max(0, Math.abs(value[i])) + (first ? 0 : SLACK)) / Math.abs(change[i]));
        }
        int leaving = -1;
        for (int i = 0; i < rows; i++) {
            if (blocked) {
                if (!blocks(i, change[i]) || Math.abs(value[i]) / Math.abs(change[i]) > nearest) continue;
                if (leaving < 0 || (first ? basis.basic[i] < basis.basic[leaving] : Math.abs(change[i]) > Math.abs(change[leaving]))) leaving = i;
            } else if (value[i] < -SLACK && change[i] < -SMALLEST_PIVOT) {
                // Nothing is in the way, so go on until the last missing value is made up for.
                if (leaving < 0 || value[i] / change[i] > value[leaving] / change[leaving]) leaving = i;
            }
        }
        return leaving;
    }

    private boolean blocks(int row, double change) {
        if (value[row] < -SLACK) return false;
        if (change > SMALLEST_PIVOT) return true;
        return change < -SMALLEST_PIVOT && fixed[basis.basic[row]] && value[row] <= SLACK;
    }

    // Dual simplex: fixes values which no longer fit the limits, while the costs stay optimal.
    private boolean repair() {
        int leaving = -1;
        for (int i = 0; i < rows; i++) {
            if (violation(i) != 0 && (leaving < 0 || Math.abs(value[i]) > Math.abs(value[leaving]))) leaving = i;
        }
        if (leaving < 0) {
            phase = Phase.OPTIMIZE;
            stalled = 0;
            return basis.updates() == 0 || refresh();
        }
        // Large problems may need about one pivot per row. Many more mean that it goes round in circles.
        if (++repairs > 3 * rows + 1000) return abandon();
        int entering = entering(leaving, violation(leaving));
        if (entering < 0) {
            if (basis.updates() > 0) return refresh();
            return hopeless(leaving) ? stop(Status.INFEASIBLE) : abandon();
        }
        double[] change = column(entering);
        basis.solve(change);
        if (Math.abs(change[leaving]) < SMALLEST_PIVOT) return basis.updates() > 0 ? refresh() : abandon();
        replace(leaving, entering, change, value[leaving] / change[leaving]);
        return true;
    }

    /** What can make up for a violation while costs stay optimal, or -1. */
    private int entering(int leaving, int sign) {
        double[] row = work;
        Arrays.fill(row, 0);
        row[leaving] = sign;
        basis.solveTransposed(row);
        double[] y = explain();
        // As above: the largest entry among those that are about equally good.
        int entering = -1;
        double nearest = Double.MAX_VALUE, bestCell = 0;
        if (cells == null) {
            cells = new double[fixed.length];
            costs = new double[fixed.length];
        }
        Arrays.fill(cells, 0);
        for (int j = 0; j < fixed.length; j++) {
            if (basis.rowOf[j] >= 0 || fixed[j]) continue;
            cells[j] = dot(j, row);
            if (cells[j] <= SMALLEST_PIVOT) continue;
            costs[j] = Math.max(0, -gain(j, y));
            nearest = Math.min(nearest, (costs[j] + EPSILON) / cells[j]);
        }
        for (int j = 0; j < cells.length; j++) {
            if (cells[j] > SMALLEST_PIVOT && cells[j] > bestCell && costs[j] / cells[j] <= nearest) {
                bestCell = cells[j];
                entering = j;
            }
        }
        return entering;
    }

    // If nothing can make up for a violation, its row alone shows that there is no solution.
    private boolean hopeless(int row) {
        conflict = new int[rows];
        conflict[row] = -violation(row);
        double[] y = explained;
        for (int i = 0; i < rows; i++) y[i] = conflict[i];
        basis.solveTransposed(y);
        if (impossible(y)) return true;
        conflict = null;
        return false;
    }

    // Leave it to the primal method, which also tells for certain whether there is a solution.
    private boolean abandon() { return relaxed ? begin(real, Phase.FEASIBLE) : relax(); }

    private void replace(int leaving, int entering, double[] change, double amount) {
        for (int i = 0; i < rows; i++) if (change[i] != 0) value[i] -= amount * change[i];
        value[leaving] = amount;
        basis.replace(leaving, entering, change);
    }

    /** Until the next call: row prices which explain the cost, or while looking for a feasible point the violation, of the basic variables. */
    private double[] explain() {
        double[] y = explained;
        for (int i = 0; i < rows; i++) {
            y[i] = 0;
            if (phase == Phase.FEASIBLE) y[i] = -violation(i);
            else if (basis.basic[i] < columns) y[i] = cost[basis.basic[i]];
        }
        basis.solveTransposed(y);
        return y;
    }

    private double gain(int variable, double[] y) {
        return (phase != Phase.FEASIBLE && variable < columns ? cost[variable] : 0) - dot(variable, y);
    }

    private double dot(int variable, double[] by) {
        if (variable >= columns) return by[variable - columns];
        double sum = 0;
        for (int k = first[variable], end = first[variable + 1]; k < end; k++) sum += amounts[k] * by[at[k]];
        return sum;
    }

    /** Until the next call: the amounts of a variable. */
    private double[] column(int variable) {
        double[] column = this.column;
        Arrays.fill(column, 0);
        if (variable >= columns) column[variable - columns] = 1;
        else for (int k = 0; k < rowsOf[variable].length; k++) column[rowsOf[variable][k]] = amountsOf[variable][k];
        return column;
    }

    private void clean(double[] y) {
        for (int i = 0; i < rows; i++) if (!fixed[columns + i] && y[i] < 0 || Math.abs(y[i]) < 1e-13) y[i] = 0;
    }

    private boolean accept(double[] y) {
        double[] x = new double[columns];
        double[] used = new double[rows], total = new double[rows];
        for (int j = 0; j < columns; j++) {
            if (basis.rowOf[j] < 0 || fixed[j]) continue;
            x[j] = Math.max(0, value[basis.rowOf[j]]);
            for (int k = 0; k < rowsOf[j].length; k++) {
                used[rowsOf[j][k]] += amountsOf[j][k] * x[j];
                total[rowsOf[j][k]] += Math.abs(amountsOf[j][k] * x[j]);
            }
        }
        for (int i = 0; i < rows; i++) {
            double over = used[i] - real[i];
            if ((fixed[columns + i] ? Math.abs(over) : over) > ACCEPTED * Math.max(1, total[i])) return false;
        }
        clean(y);
        for (int j = 0; j < columns; j++) if (!fixed[j] && gain(j, y) > ACCEPTED) return false;
        for (int j = 0; j < columns; j++) x[j] *= columnScale[j];
        for (int i = 0; i < rows; i++) y[i] *= rowScale[i] * costUnit;
        values = x;
        prices = y.clone();
        return true;
    }

    private boolean impossible(double[] y) {
        clean(y);
        double sum = 0, total = 0;
        for (int i = 0; i < rows; i++) {
            sum += y[i] * real[i];
            total += Math.abs(y[i] * real[i]);
        }
        if (!(sum < -EPSILON * total)) return false;
        for (int j = 0; j < columns; j++) if (!fixed[j]) {
            // Prices may differ by many orders of magnitude, and so do their errors.
            double size = 1;
            for (int k = 0; k < rowsOf[j].length; k++) size = Math.max(size, Math.abs(amountsOf[j][k] * y[rowsOf[j][k]]));
            if (dot(j, y) < -ACCEPTED * size) return false;
        }
        for (int i = 0; i < rows; i++) y[i] *= rowScale[i];
        prices = y.clone();
        return true;
    }
}
