package com.y271727uy.computatio.api.linear;

import com.y271727uy.computatio.algorithm.linear.SimplexSolver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Describes a linear program: choose how much of each column to use, never less than zero, so that every row keeps
 * its limit and the total worth is as high as possible. Rows and columns are numbered from 0 in the order they are
 * added. To minimise, negate the worths.
 *
 * <pre>{@code
 * var program = new LinearProgram();
 * int wood = program.atMost(100), hours = program.atMost(40);
 * program.column(3, new int[]{wood, hours}, new double[]{5, 1});   // a chair is worth 3
 * program.column(8, new int[]{wood, hours}, new double[]{10, 4});  // a table is worth 8
 * var solver = program.solver();
 * if (solver.solve() == LinearSolver.Status.OPTIMAL) use(solver.values());
 * }</pre>
 * <p><b>Limits:</b> no whole numbers, and no column below zero (split it into two with opposite signs instead). Only
 * amounts other than zero are stored, so many rows are fine as long as each column touches few of them.</p>
 * <p>An infinite limit means that there is none. Limits beyond 1e300 are treated as 1e300.</p>
 * <p>Mutable and not thread-safe. Solvers do not notice later changes.</p>
 *
 * <p>中文：描述一个线性规划：决定每列用多少（不能小于零），使每行都不突破限额，且总价值尽量高。行和列按加入顺序从 0 编号。要求最小值时，把价值取负。
 * 用法见上面的示例。</p>
 * <p><b>限制：</b>不支持整数约束；列不能小于零（需要时拆成符号相反的两列）。只存储非零数量，所以行很多也没关系，只要每列涉及的行不多。
 * 限额为无穷大表示没有限额，超出 1e300 的按 1e300 计算。对象可变，非线程安全；已创建的求解器不受之后修改的影响。</p>
 */
public final class LinearProgram {
    // Leaves room for scaling.
    private static final double MOST = 1e300;

    private final List<SimplexSolver.Kind> kinds = new ArrayList<>();
    private final List<Double> limits = new ArrayList<>();
    private final List<Double> worths = new ArrayList<>();
    private final List<int[]> rowsOf = new ArrayList<>();
    private final List<double[]> amountsOf = new ArrayList<>();

    /**
     * Adds a row whose total may not exceed {@code limit}, and returns its number.
     *
     * <p>中文：加入一行，其总量不得超过 {@code limit}。返回行号。</p>
     */
    public int atMost(double limit) { return row(SimplexSolver.Kind.AT_MOST, limit); }

    /**
     * Adds a row whose total may not be below {@code limit}, and returns its number.
     *
     * <p>中文：加入一行，其总量不得低于 {@code limit}。返回行号。</p>
     */
    public int atLeast(double limit) { return row(SimplexSolver.Kind.AT_LEAST, limit); }

    /**
     * Adds a row whose total has to be {@code limit}, and returns its number. Kept only up to rounding errors.
     *
     * <p>中文：加入一行，其总量必须等于 {@code limit}（允许舍入误差）。返回行号。</p>
     */
    public int exactly(double limit) { return row(SimplexSolver.Kind.EXACTLY, limit); }

    private int row(SimplexSolver.Kind kind, double limit) {
        limits.add(limit(kind, limit));
        kinds.add(kind);
        return kinds.size() - 1;
    }

    /**
     * Adds a column and returns its number. One unit of it is worth {@code worth} and adds {@code amounts[k]} to row
     * {@code rows[k]}. Amounts for the same row are summed up. The rows have to exist already.
     *
     * <p>中文：加入一列并返回列号。每一单位价值 {@code worth}，并给第 {@code rows[k]} 行加上 {@code amounts[k]}。同一行的数量会累加。
     * 所涉及的行必须已经存在。</p>
     *
     * @throws IllegalArgumentException if a number is not finite, or the arrays differ in length（有数不是有限值，或两个数组长度不同）
     * @throws IndexOutOfBoundsException if a row does not exist（行不存在）
     */
    public int column(double worth, int[] rows, double[] amounts) {
        finite(worth);
        if (rows.length != amounts.length) throw new IllegalArgumentException("Each row needs one amount");
        int[] at = new int[rows.length];
        double[] sums = new double[rows.length];
        int count = 0;
        for (int k = 0; k < rows.length; k++) {
            Objects.checkIndex(rows[k], kinds.size());
            int known = 0;
            while (known < count && at[known] != rows[k]) known++;
            at[known] = rows[k];
            sums[known] += finite(amounts[k]);
            if (known == count) count++;
        }
        int kept = 0;
        for (int k = 0; k < count; k++) if (sums[k] != 0) {
            at[kept] = at[k];
            sums[kept++] = sums[k];
        }
        rowsOf.add(Arrays.copyOf(at, kept));
        amountsOf.add(Arrays.copyOf(sums, kept));
        worths.add(worth);
        return worths.size() - 1;
    }

    /**
     * How many rows there are.
     *
     * <p>中文：行数。</p>
     */
    public int rowCount() { return kinds.size(); }

    /**
     * How many columns there are.
     *
     * <p>中文：列数。</p>
     */
    public int columnCount() { return worths.size(); }

    /**
     * A solver for the program as it is now.
     *
     * <p>中文：针对当前内容的求解器。</p>
     */
    public LinearSolver solver() {
        return new LinearSolver(new SimplexSolver(kinds.toArray(SimplexSolver.Kind[]::new), doubles(limits),
            doubles(worths), rowsOf.toArray(int[][]::new), amountsOf.stream().map(double[]::clone).toArray(double[][]::new)),
            kinds.toArray(SimplexSolver.Kind[]::new), columnCount());
    }

    /** The limit as the solver takes it: a huge one instead of none. */
    static double limit(SimplexSolver.Kind kind, double limit) {
        boolean none = kind == SimplexSolver.Kind.AT_MOST && limit == Double.POSITIVE_INFINITY
            || kind == SimplexSolver.Kind.AT_LEAST && limit == Double.NEGATIVE_INFINITY;
        return Math.max(-MOST, Math.min(MOST, none ? limit : finite(limit)));
    }

    private static double[] doubles(List<Double> source) {
        return source.stream().mapToDouble(Double::doubleValue).toArray();
    }

    static double finite(double value) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Not a finite number: " + value);
        return value;
    }
}
