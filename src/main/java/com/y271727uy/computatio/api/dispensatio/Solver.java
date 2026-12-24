package com.y271727uy.computatio.api.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;
import com.y271727uy.computatio.algorithm.dispensatio.AllotmentSolver;
import com.y271727uy.computatio.algorithm.dispensatio.Model;
import com.y271727uy.computatio.algorithm.dispensatio.Shortage;

import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Solves a {@link Dispensatio}, at once or spread over many calls of {@link #step}. Mutable and not thread-safe, but
 * may be handed from one thread to another between steps.
 *
 * <h2>Usage</h2>
 * <p>The first plan is often there long before the solver is finished, and the rest of the time goes into cheaper ones.
 * To show something early, take the plan after {@link #findPlan} and again at the end:</p>
 * <pre>{@code
 * if (solver.findPlan()) show(solver.plan());
 * while (!cancelled && solver.step()) { }
 * if (solver.hasPlan()) show(solver.plan());
 * }</pre>
 * <p>A plan does not change once taken and may be used by any thread.</p>
 *
 * <h2>Limits and risks</h2>
 * <ul>
 *   <li>{@link Status#UNDECIDED} must not be shown as "impossible". It is most likely with small amounts of things that
 *   come back and loops that barely get going.</li>
 *   <li>There is no cancellation inside a step. Steps usually took a few milliseconds and up to 50 on test problems with
 *   4,000 to 13,000 processes, but 3 seconds with amounts of some 300 digits, and no bound is guaranteed. Do not solve
 *   on a thread that must not wait.</li>
 *   <li>A solver keeps much more memory than a plan until it is finished. Drop it once it is not needed.</li>
 * </ul>
 *
 * <h2>中文</h2>
 * <p>求解 {@link Dispensatio}，可以一次完成，也可以分多次调用 {@link #step}。对象可变，非线程安全，但可以在两步之间交给另一个线程。
 * 第一个方案往往很早就有，其余时间用来寻找更便宜的，所以可以按上面的示例先显示、后更新。取出的方案不会再变，任何线程都能使用。</p>
 * <p><b>限制与风险：</b></p>
 * <ul>
 *   <li>{@link Status#UNDECIDED} 不能当成“做不到”显示。返还物数量很少，或循环勉强才能启动时，最容易出现这种结果。</li>
 *   <li>单个步骤内部无法取消。在 4,000～13,000 个工序的测试题上，一步通常几毫秒，最长约 50 毫秒；数量有三百位左右时出现过 3 秒。
 *   不保证上限。不要在不能等待的线程上求解。</li>
 *   <li>求解器在结束前占用的内存远多于方案，不需要时请及时丢弃。</li>
 * </ul>
 */
public final class Solver<N, P> {
    /**
     * How far a solver has come.
     *
     * <p>中文：求解进行到了哪一步。</p>
     */
    public enum Status {
        /**
         * Not finished, but there may be a plan already, see {@link #hasPlan}.
         *
         * <p>中文：尚未结束，但可能已经有方案，见 {@link #hasPlan}。</p>
         */
        RUNNING,
        /**
         * There is a plan, checked by executing it with exact numbers. It need not be the cheapest, see {@link #lowerBound}.
         *
         * <p>中文：有方案，并已用精确数字模拟执行核对过。不一定是最便宜的，见 {@link #lowerBound}。</p>
         */
        SOLVED,
        /**
         * Proven with exact numbers that the demand cannot be met.
         *
         * <p>中文：已用精确数字证明需求无法满足。</p>
         */
        IMPOSSIBLE,
        /**
         * Neither a plan nor a proof was found. There may well be a plan.
         *
         * <p>中文：既没找到方案，也没找到证明。<b>很可能其实有方案。</b></p>
         */
        UNDECIDED
    }

    private final Model<N, P> model;
    private final AllotmentSolver<N, P> solver;
    private final Limits limits;

    Solver(Model<N, P> model, AllotmentSolver<N, P> solver, Limits limits) {
        this.model = model;
        this.solver = solver;
        this.limits = limits;
    }

    /**
     * Does a small piece of work. False once finished.
     *
     * <p>中文：做一小步。结束后返回 false。</p>
     */
    public boolean step() { return solver.step(); }

    /**
     * Works until finished, which includes looking for cheaper plans.
     *
     * <p>中文：一直算到结束，包括寻找更便宜的方案。</p>
     */
    public Status solve() {
        while (solver.step()) { }
        return status();
    }

    /**
     * Works until there is a plan, or until finished without one. Later calls return at once if there is a plan. False may
     * mean {@link Status#IMPOSSIBLE} or {@link Status#UNDECIDED}, so ask for the {@link #status} then.
     *
     * <p>中文：算到有方案为止，或者直到结束也没有。已有方案时会立即返回。返回 false 可能是 {@link Status#IMPOSSIBLE}，也可能是
     * {@link Status#UNDECIDED}，请再看 {@link #status}。</p>
     */
    public boolean findPlan() {
        while (!solver.solved() && solver.step()) { }
        return solver.solved();
    }

    /**
     * Whether there is a plan. If so, there always will be, and the solver can only finish as {@link Status#SOLVED}.
     *
     * <p>中文：是否已有方案。一旦有了就一直有，最终状态只会是 {@link Status#SOLVED}。</p>
     */
    public boolean hasPlan() { return solver.solved(); }

    /**
     * The cost of the current plan, which never rises. Cheaper to ask for than {@link #plan}.
     *
     * <p>中文：当前方案的成本，只降不升。查询它比取 {@link #plan} 省。</p>
     *
     * @throws IllegalStateException if there is no plan（还没有方案）
     */
    public BigInteger cost() {
        requirePlan();
        return solver.cost().toBigInteger();
    }

    /**
     * How far the solver has come.
     *
     * <p>中文：当前状态。</p>
     */
    public Status status() { return Status.valueOf(solver.status().name()); }

    /**
     * Roughly how much was calculated so far, in the units of {@link Limits}. Not a measure of time.
     *
     * <p>中文：到目前为止大致计算了多少，单位同 {@link Limits}。不能当作时间。</p>
     */
    public long effort() { return solver.effort(); }

    /**
     * A cost that no plan can stay below, 0 until something better is known. If it equals the cost of the plan, there is no
     * cheaper one. A gap says nothing: on test problems the bound was reached for less than a fifth of the plans, although
     * many others may be the cheapest, too.
     *
     * <p>中文：任何方案的成本都不会低于它；在得到更好的结果之前是 0。如果等于方案成本，就不存在更便宜的方案。两者有差距并不说明什么：测试题中只有不到五分之一的方案
     * 达到这个下界，其余的也可能已经最便宜。</p>
     */
    public BigInteger lowerBound() { return solver.lowerBound().toBigInteger(); }

    /**
     * The cheapest plan so far, which is ready to use even while the solver is still running. Made anew by every call.
     *
     * <p>中文：目前最便宜的方案，求解仍在进行时也可以直接使用。每次调用都会重新生成。</p>
     *
     * @throws IllegalStateException if there is no plan（还没有方案）
     */
    public Plan<N, P> plan() {
        requirePlan();
        var rounds = solver.rounds().stream().map(round -> new Plan.Round<>(round.steps().stream()
            .map(step -> new Plan.Step<>(step.process(), step.times().toBigInteger(), step.used().stream().map(Solver::exact).toList()))
            .toList(), round.times().toBigInteger())).toList();
        return new Plan<>(rounds, solver.cost().toBigInteger(), exact(solver.remaining()));
    }

    /**
     * Why the demand cannot be met.
     *
     * <p>中文：需求为什么无法满足。</p>
     *
     * @throws IllegalStateException unless the status is {@link Status#IMPOSSIBLE}（状态不是 {@link Status#IMPOSSIBLE}）
     */
    public Impossibility<N> impossibility() {
        require(Status.IMPOSSIBLE);
        return new Impossibility<>(solver.unreachable(), exact(solver.weights()));
    }

    /**
     * An addition to the stock which is enough to meet the demand. An empty map means that the stock is enough after all,
     * an empty optional that nothing was found.
     *
     * <p><b>Limits:</b> it is not necessarily the least addition, nor the only one, and it ignores costs. It prefers what no
     * process yields. On small random test problems nothing was found in 13 % of the cases.</p>
     *
     * <p><b>Risk:</b> solves another problem, or two, on the calling thread and without steps, so it may take longer than
     * {@link #solve}. The result is not kept. Solving with the addition may still end as {@link Status#UNDECIDED}.</p>
     *
     * <p>中文：给库存补上这些就足以满足需求。空表表示库存其实已经够了；空的 Optional 表示没有找到。</p>
     * <p><b>限制：</b>不一定是最少的补法，也不是唯一的，而且不考虑成本。优先补没有工序能产出的东西。在小型随机测试题中，有 13% 没有找到结果。</p>
     * <p><b>风险：</b>它会在当前线程上另外求解一到两道题，不能分步，可能比 {@link #solve} 更久。结果不会缓存。补上之后再求解，仍可能得到
     * {@link Status#UNDECIDED}。</p>
     */
    public Optional<Map<N, BigInteger>> shortage() {
        if (hasPlan()) return Optional.of(Map.of());
        return Optional.ofNullable(Shortage.of(model, limits.maxEffort())).map(Solver::exact);
    }

    private void requirePlan() {
        if (!hasPlan()) throw new IllegalStateException("There is no plan, status is " + status());
    }

    private void require(Status needed) {
        if (status() != needed) throw new IllegalStateException("Needs " + needed + ", but is " + status());
    }

    private static <N> Map<N, BigInteger> exact(Map<N, PlannerAmount> amounts) {
        var result = new LinkedHashMap<N, BigInteger>();
        amounts.forEach((node, amount) -> result.put(node, amount.toBigInteger()));
        return Collections.unmodifiableMap(result);
    }
}
