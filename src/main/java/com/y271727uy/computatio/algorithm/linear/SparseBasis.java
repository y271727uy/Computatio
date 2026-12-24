package com.y271727uy.computatio.algorithm.linear;

import java.util.Arrays;

/**
 * The basic columns of a simplex tableau as sparse triangular factors, followed by one update per pivot since.
 *
 * <p>Variables are the given columns, then one unit column per row. Rebuilding regularly from the original numbers
 * keeps large sparse problems fast and rounding errors small.</p>
 */
final class SparseBasis {
    private static final int UPDATES = 64;
    private static final double TINY = 1e-14;
    private static final int[] NO_ROWS = {};
    private static final double[] NOTHING = {};

    private final int rows;
    private final int variables;
    private final int[][] rowsOf;
    private final double[][] amountsOf;
    // The basic variable of each row, and the row of each basic variable or -1.
    final int[] basic;
    final int[] rowOf;

    // Elimination order as rows. Step k uses lower[k] below and upper[k] above its diagonal.
    private final int[] order;
    private final int[][] lowerRows;
    private final double[][] lower;
    private final int[][] upperRows;
    private final double[][] upper;
    private final double[] diagonal;
    private final int[] updateRow;
    private final int[][] updateRows;
    private final double[][] update;
    private final double[] updatePivot;
    private int updates;

    private final int[] step;
    private final double[] work;
    private final int[] list;
    // Only used while rebuilding.
    private final int[] columns, rowCount, start, fill;
    private int done;

    SparseBasis(int rows, int[][] rowsOf, double[][] amountsOf) {
        this.rows = rows;
        this.rowsOf = rowsOf;
        this.amountsOf = amountsOf;
        variables = rowsOf.length;
        basic = new int[rows];
        rowOf = new int[variables + rows];
        Arrays.fill(rowOf, -1);
        for (int i = 0; i < rows; i++) {
            basic[i] = variables + i;
            rowOf[variables + i] = i;
        }
        order = new int[rows];
        lowerRows = new int[rows][];
        lower = new double[rows][];
        upperRows = new int[rows][];
        upper = new double[rows][];
        diagonal = new double[rows];
        updateRow = new int[UPDATES];
        updateRows = new int[UPDATES][];
        update = new double[UPDATES][];
        updatePivot = new double[UPDATES];
        step = new int[rows];
        work = new double[rows];
        list = new int[rows];
        columns = new int[rows];
        rowCount = new int[rows];
        start = new int[rows + 1];
        fill = new int[rows + 1];
    }

    /** Pivots since the last {@link #rebuild}. */
    int updates() { return updates; }

    boolean full() { return updates == UPDATES; }

    /** Makes {@code entering} basic in {@code row}; {@code change} is its solved column. */
    void replace(int row, int entering, double[] change) {
        rowOf[basic[row]] = -1;
        basic[row] = entering;
        rowOf[entering] = row;
        update(row, change);
    }

    /** Columns which depend on others are replaced by the unused rest of a row. False if even that fails. */
    boolean rebuild() {
        updates = 0;
        done = 0;
        Arrays.fill(step, -1);
        System.arraycopy(basic, 0, columns, 0, rows);
        for (int variable : columns) rowOf[variable] = -1;
        int count = 0;
        for (int variable : columns) {
            if (variable >= variables) eliminated(variable - variables, 1, NO_ROWS, NOTHING, NO_ROWS, NOTHING, variable);
            else columns[count++] = variable;
        }
        // Most columns can be put in triangular order: take those with a single open row while there are any.
        int[] open = new int[count];
        Arrays.fill(rowCount, 0);
        for (int c = 0; c < count; c++) for (int row : rowsOf[columns[c]]) if (step[row] < 0) {
            open[c]++;
            rowCount[row]++;
        }
        for (int i = 0; i < rows; i++) start[i + 1] = start[i] + rowCount[i];
        int[] users = new int[start[rows]];
        System.arraycopy(start, 0, fill, 0, start.length);
        for (int c = 0; c < count; c++) for (int row : rowsOf[columns[c]]) if (step[row] < 0) users[fill[row]++] = c;
        int[] queue = new int[count];
        boolean[] taken = new boolean[count];
        int head = 0, tail = 0;
        for (int c = 0; c < count; c++) if (open[c] == 1) queue[tail++] = c;
        while (head < tail) {
            int c = queue[head++];
            if (open[c] != 1) continue;
            int pivot = -1;
            for (int row : rowsOf[columns[c]]) if (step[row] < 0) pivot = row;
            if (!eliminate(columns[c], pivot, rowCount)) continue;
            taken[c] = true;
            for (int k = start[pivot]; k < start[pivot + 1]; k++) {
                int other = users[k];
                if (!taken[other] && --open[other] == 1) queue[tail++] = other;
            }
        }
        // The rest is a small dense core. Short columns first keeps it sparse.
        long[] rest = new long[count];
        int left = 0;
        for (int c = 0; c < count; c++) if (!taken[c]) {
            for (int row : rowsOf[columns[c]]) if (step[row] >= 0) rowCount[row] = 0;
            rest[left++] = (long) open[c] << 32 | c;
        }
        Arrays.sort(rest, 0, left);
        for (int k = 0; k < left; k++) eliminate(columns[(int) rest[k]], -1, rowCount);
        for (int i = 0; i < rows; i++) {
            if (step[i] < 0) eliminated(i, 1, NO_ROWS, NOTHING, NO_ROWS, NOTHING, variables + i);
        }
        return done == rows;
    }

    private boolean eliminate(int variable, int pivot, int[] rowCount) {
        int[] at = rowsOf[variable];
        for (int k = 0; k < at.length; k++) work[at[k]] = amountsOf[variable][k];
        int count;
        if (pivot >= 0) {
            count = at.length;
            System.arraycopy(at, 0, list, 0, count);
        } else {
            for (int k = 0; k < done; k++) {
                if (lower[k].length == 0) continue;
                double by = work[order[k]];
                if (by == 0) continue;
                for (int e = 0; e < lower[k].length; e++) work[lowerRows[k][e]] -= by * lower[k][e];
            }
            count = 0;
            double largest = 0;
            for (int i = 0; i < rows; i++) {
                if (Math.abs(work[i]) < TINY) {
                    work[i] = 0;
                    continue;
                }
                list[count++] = i;
                if (step[i] < 0) largest = Math.max(largest, Math.abs(work[i]));
            }
            // Any large enough entry will do, so choose the row used least.
            for (int k = 0; k < count; k++) {
                int row = list[k];
                if (step[row] < 0 && Math.abs(work[row]) >= 0.1 * largest
                    && (pivot < 0 || rowCount[row] < rowCount[pivot])) pivot = row;
            }
        }
        if (pivot < 0 || Math.abs(work[pivot]) < 1e-11) {
            for (int k = 0; k < count; k++) work[list[k]] = 0;
            return false;
        }
        int above = 0;
        for (int k = 0; k < count; k++) if (step[list[k]] >= 0) above++;
        int below = count - above - 1;
        int[] upRows = above == 0 ? NO_ROWS : new int[above], downRows = below == 0 ? NO_ROWS : new int[below];
        double[] up = above == 0 ? NOTHING : new double[above], down = below == 0 ? NOTHING : new double[below];
        double by = work[pivot];
        int u = 0, d = 0;
        for (int k = 0; k < count; k++) {
            int row = list[k];
            if (step[row] >= 0) {
                upRows[u] = row;
                up[u++] = work[row];
            } else if (row != pivot) {
                downRows[d] = row;
                down[d++] = work[row] / by;
            }
            work[row] = 0;
        }
        eliminated(pivot, by, downRows, down, upRows, up, variable);
        return true;
    }

    private void eliminated(int row, double by, int[] downRows, double[] down, int[] upRows, double[] up, int variable) {
        order[done] = row;
        diagonal[done] = by;
        lowerRows[done] = downRows;
        lower[done] = down;
        upperRows[done] = upRows;
        upper[done] = up;
        step[row] = done++;
        // A basic variable belongs to the row it was eliminated with.
        basic[row] = variable;
        rowOf[variable] = row;
    }

    private void update(int row, double[] change) {
        int count = 0;
        for (int i = 0; i < rows; i++) if (i != row && Math.abs(change[i]) > TINY) list[count++] = i;
        int[] at = Arrays.copyOf(list, count);
        double[] amounts = new double[count];
        for (int k = 0; k < count; k++) amounts[k] = change[at[k]];
        updateRow[updates] = row;
        updateRows[updates] = at;
        update[updates] = amounts;
        updatePivot[updates++] = change[row];
    }

    /** Replace a combination of rows by the amounts of the basic variables that yield it. */
    void solve(double[] x) {
        for (int k = 0; k < rows; k++) {
            double by = x[order[k]];
            if (by != 0) for (int e = 0; e < lower[k].length; e++) x[lowerRows[k][e]] -= by * lower[k][e];
        }
        for (int k = rows - 1; k >= 0; k--) {
            double by = x[order[k]];
            if (by == 0) continue;
            x[order[k]] = by /= diagonal[k];
            for (int e = 0; e < upper[k].length; e++) x[upperRows[k][e]] -= by * upper[k][e];
        }
        for (int k = 0; k < updates; k++) {
            double by = x[updateRow[k]];
            if (by == 0) continue;
            x[updateRow[k]] = by /= updatePivot[k];
            for (int e = 0; e < update[k].length; e++) x[updateRows[k][e]] -= by * update[k][e];
        }
    }

    /** Replace values of the basic variables by the row prices that explain them. */
    void solveTransposed(double[] x) {
        for (int k = updates - 1; k >= 0; k--) {
            double sum = x[updateRow[k]];
            for (int e = 0; e < update[k].length; e++) sum -= update[k][e] * x[updateRows[k][e]];
            x[updateRow[k]] = sum / updatePivot[k];
        }
        for (int k = 0; k < rows; k++) {
            double sum = x[order[k]];
            for (int e = 0; e < upper[k].length; e++) sum -= upper[k][e] * x[upperRows[k][e]];
            x[order[k]] = sum / diagonal[k];
        }
        for (int k = rows - 1; k >= 0; k--) {
            double sum = x[order[k]];
            for (int e = 0; e < lower[k].length; e++) sum -= lower[k][e] * x[lowerRows[k][e]];
            x[order[k]] = sum;
        }
    }
}
