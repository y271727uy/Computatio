package com.y271727uy.computatio.api.linear;

import com.y271727uy.computatio.algorithm.linear.SimplexSolver;

import java.util.Objects;

/**
 * Solves a {@link LinearProgram}, at once or spread over many calls of {@link #step}. After a change it continues from
 * the last result, which is usually much faster than starting over.
 *
 * <h2>Risks</h2>
 * <ul>
 *   <li>Calculates with doubles. Limits may be exceeded by tiny amounts, and a share that ought to be 3 may come out as
 *   2.9999999. Do not simply cut off fractions.</li>
 *   <li><b>No status is a proof</b>, not even {@link Status#INFEASIBLE}. Check what matters, including
 *   {@link #infeasibility}, with exact numbers.</li>
 *   <li>If amounts differ by many orders of magnitude, small ones may get lost or the result may be
 *   {@link Status#UNDECIDED}. Choose units so that the numbers are of similar size.</li>
 *   <li>Often several solutions are equally good. Which one comes out may change with the version of this library.</li>
 * </ul>
 * <p>Mutable and not thread-safe.</p>
 *
 * <h2>中文</h2>
 * <p>求解 {@link LinearProgram}，可以一次完成，也可以分多次调用 {@link #step}。修改后会从上次的结果继续，通常比重新开始快得多。对象可变，非线程安全。</p>
 * <p><b>风险：</b></p>
 * <ul>
 *   <li>用 double 计算。限额可能被极小地突破，本应是 3 的份额可能得到 2.9999999，不要直接截掉小数。</li>
 *   <li><b>任何状态都不是证明</b>，{@link Status#INFEASIBLE} 也不是。重要的结论，包括 {@link #infeasibility}，请用精确数字核对。</li>
 *   <li>数量相差很多个数量级时，小的可能被淹没，结果也可能是 {@link Status#UNDECIDED}。请选择合适的单位，让各数大小相近。</li>
 *   <li>常有多个同样好的解，具体得到哪一个可能随本库版本变化。</li>
 * </ul>
 */
public final class LinearSolver {
    /**
     * How far a solver has come.
     *
     * <p>中文：求解进行到了哪一步。</p>
     */
    public enum Status {
        /**
         * Not finished, or changed since.
         *
         * <p>中文：尚未结束，或结束后又有修改。</p>
         */
        RUNNING,
        /**
         * Nothing is worth more, up to rounding errors.
         *
         * <p>中文：在舍入误差范围内，没有价值更高的选择。</p>
         */
        OPTIMAL,
        /**
         * No choice keeps all limits, up to rounding errors.
         *
         * <p>中文：在舍入误差范围内，没有任何选择能满足全部限额。</p>
         */
        INFEASIBLE,
        /**
         * The worth can grow forever.
         *
         * <p>中文：价值可以无限增长。</p>
         */
        UNBOUNDED,
        /**
         * Given up because of rounding errors or too many steps. Says nothing about the program.
         *
         * <p>中文：因舍入误差或步数过多而放弃。不说明题目本身有解还是无解。</p>
         */
        UNDECIDED
    }

    private final SimplexSolver solver;
    private final SimplexSolver.Kind[] kinds;
    private final int columns;
    // The last solution, as long as it still keeps all limits.
    private double[] last;

    LinearSolver(SimplexSolver solver, SimplexSolver.Kind[] kinds, int columns) {
        this.solver = solver;
        this.kinds = kinds;
        this.columns = columns;
    }

    /**
     * Does a small piece of work. False once finished.
     *
     * <p>中文：做一小步。结束后返回 false。</p>
     */
    public boolean step() { return solver.step(); }

    /**
     * Works until finished. There is no limit but the number of steps; use {@link #step} to be able to stop.
     *
     * <p>中文：一直算到结束。除步数外没有其他限制；需要中途停下时请用 {@link #step}。</p>
     */
    public Status solve() {
        while (solver.step()) { }
        return status();
    }

    /**
     * How far the solver has come.
     *
     * <p>中文：当前状态。</p>
     */
    public Status status() { return Status.valueOf(solver.status().name()); }

    /**
     * Roughly how much was calculated so far, for sharing a budget between solvers.
     *
     * <p>中文：到目前为止大致计算了多少，用于在多个求解器之间分配预算。</p>
     */
    public long effort() { return solver.effort(); }

    /**
     * Whether there is a solution to take. Once there is one, it stays available while only worths change or bans are
     * lifted, even if the solver is not finished or gave up. So it is safe to stop looking for a better one at any time.
     *
     * <p>中文：是否有可取用的解。得到解之后，只要没有改限额、也没有禁用列，它就一直可用，哪怕求解器还没算完或已放弃。
     * 所以寻找更好的解时，可以随时停下。</p>
     */
    public boolean hasValues() { return solver.status() == SimplexSolver.Status.OPTIMAL || last != null; }

    /**
     * How much of each column to use. Fractions in general. The best choice if the status is {@link Status#OPTIMAL},
     * otherwise the last one that was, which keeps all limits but was meant for other worths.
     *
     * <p>中文：每列用多少，一般是小数。状态为 {@link Status#OPTIMAL} 时是最优解；否则是上一次的最优解，它满足所有限额，但对应的是修改前的价值。</p>
     *
     * @throws IllegalStateException unless {@link #hasValues}（{@link #hasValues} 为假）
     */
    public double[] values() {
        if (!hasValues()) throw new IllegalStateException("There is no solution, status is " + status());
        return (solver.status() == SimplexSolver.Status.OPTIMAL ? solver.values() : last).clone();
    }

    private void keep() { if (solver.status() == SimplexSolver.Status.OPTIMAL) last = solver.values(); }

    /**
     * How much the best worth changes per unit by which the limit of each row is raised, as long as the change is
     * small. For any limits, their sum weighted by these prices is an upper bound of the worth, up to rounding errors.
     *
     * <p>中文：每行的限额提高一单位时，最高价值变化多少，只在变化很小时成立。对任意限额，按这些价格加权求和都是价值的上界（允许舍入误差）。</p>
     *
     * @throws IllegalStateException unless the status is {@link Status#OPTIMAL}（状态不是 {@link Status#OPTIMAL}）
     */
    public double[] prices() {
        require(Status.OPTIMAL);
        return solver.prices().clone();
    }

    /**
     * Weights which show that there is no solution: summing up the rows with them leaves no column below zero, yet
     * demands a total below zero. Not negative for upper limits, not positive for lower limits. Banned columns are
     * left out of account. Subject to rounding errors, so repeat the sum with exact numbers if it has to be certain.
     *
     * <p>中文：说明无解的权重：用它们把各行加起来，没有任何一列小于零，却要求总量小于零。上限行的权重不为负，下限行的不为正，被禁用的列不计入。
     * 会受舍入误差影响，需要确定结论时请用精确数字重算一遍。</p>
     *
     * @throws IllegalStateException unless the status is {@link Status#INFEASIBLE}（状态不是 {@link Status#INFEASIBLE}）
     */
    public double[] infeasibility() {
        require(Status.INFEASIBLE);
        return solver.prices().clone();
    }

    private void require(Status needed) {
        if (status() != needed) throw new IllegalStateException("Needs " + needed + ", but is " + status());
    }

    /**
     * Replaces the limit of a row, infinite for none. The solver is no longer finished then.
     *
     * <p>中文：更换某一行的限额。之后需要继续求解。</p>
     */
    public void limit(int row, double limit) {
        double taken = LinearProgram.limit(kinds[Objects.checkIndex(row, kinds.length)], limit);
        last = null;
        solver.limit(row, taken);
    }

    /**
     * Replaces the worth of every column. The solver is no longer finished then.
     *
     * <p>中文：更换所有列的价值。之后需要继续求解。</p>
     */
    public void worth(double[] worths) {
        if (worths.length != columns) throw new IllegalArgumentException("Each column needs one worth");
        for (double worth : worths) LinearProgram.finite(worth);
        keep();
        solver.objective(worths);
    }

    /**
     * Stops using a column. The solver is no longer finished then.
     *
     * <p>中文：禁用某一列。之后需要继续求解。</p>
     */
    public void ban(int column) {
        Objects.checkIndex(column, columns);
        last = null;
        solver.ban(column, true);
    }

    /**
     * Lifts a {@link #ban}. The solver is no longer finished then.
     *
     * <p>中文：解除 {@link #ban}。之后需要继续求解。</p>
     */
    public void allow(int column) {
        Objects.checkIndex(column, columns);
        keep();
        solver.ban(column, false);
    }
}
