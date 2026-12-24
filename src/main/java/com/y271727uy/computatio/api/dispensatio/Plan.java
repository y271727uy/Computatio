package com.y271727uy.computatio.api.dispensatio;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/**
 * An executable solution. Doing the rounds in order starts from the stock and never uses anything before it is there.
 * Immutable, exact, and checked before it is handed out.
 *
 * <pre>{@code
 * for (var round : plan.rounds())
 *     for (var lap = BigInteger.ZERO; lap.compareTo(round.times()) < 0; lap = lap.add(BigInteger.ONE))
 *         for (var step : round.steps()) execute(step.process(), step.times(), step.used());
 * }</pre>
 * <p><b>Risk:</b> {@code round.times()} may be astronomically large, so do not unroll it blindly. A plan refers to the
 * stock it was made for. If that has changed in the meantime, solve again.</p>
 *
 * <p>中文：可以照着执行的方案。从库存开始依次完成各轮，不会用到尚未得到的东西。对象不可变，数字精确，交出前已核对。执行方法见上面的示例。</p>
 * <p><b>风险：</b>{@code round.times()} 可能大得惊人，不要盲目展开成逐次执行。方案只对应求解时的库存；库存若已变化，请重新求解。</p>
 *
 * @param rounds    what to do, in order; empty if the stock is enough（按顺序要做的事；库存已够时为空）
 * @param cost      the cost of all executions（全部执行的总成本）
 * @param remaining everything that is there at the end, including what was demanded（结束时剩下的一切，包括所要求的）
 */
public record Plan<N, P>(List<Round<N, P>> rounds, BigInteger cost, Map<N, BigInteger> remaining) {
    /**
     * Do all {@code steps} in order, and that {@code times} times over. The steps must not be merged across repetitions, as
     * later ones may depend on what earlier ones yield.
     *
     * <p>中文：按顺序做完全部 {@code steps}，并整体重复 {@code times} 次。不能把各次重复中的同一步合并，因为后面的重复可能依赖前面的产物。</p>
     */
    public record Round<N, P>(List<Step<N, P>> steps, BigInteger times) {}

    /**
     * Execute {@code process} {@code times} times at once, that is, without waiting for what these executions yield.
     *
     * <p>中文：一次性执行 {@code process} 共 {@code times} 次，不需要等待这些执行的产物。</p>
     *
     * @param used for each input, how much is taken from which node by all these executions together
     *             （每项输入从哪个节点取走多少，是这些执行的合计）
     */
    public record Step<N, P>(P process, BigInteger times, List<Map<N, BigInteger>> used) {}
}
