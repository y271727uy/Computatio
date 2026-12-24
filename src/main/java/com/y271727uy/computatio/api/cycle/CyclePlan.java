package com.y271727uy.computatio.api.cycle;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/**
 * Complete answer of one cycle solve in the caller's key and recipe types. Every map keeps the solver's entries and
 * insertion order.
 *
 * <h2>When start-up stock is missing</h2>
 * <p>If {@code seedShortfall} is not empty, the plan is a report of what is missing and must not be executed.
 * {@code firings} is worked out from the stock alone, before the missing seed is known. The seed is not counted towards
 * the required amount, as if it were borrowed and given back at the end. So once it is really in stock, fewer firings
 * may do: add what is missing to the stock and solve again.</p>
 * <p>Example: one template and 7 diamonds yield two templates, and 1000 templates are required. With none in stock,
 * this reports 1000 firings, a seed of 1 and 1001 templates at the end. With one in stock, 999 firings yield exactly
 * 1000. The material listed for the first case is therefore enough for one firing more than necessary.</p>
 *
 * <h2>中文：缺少启动库存时</h2>
 * <p>如果 {@code seedShortfall} 不为空，这份结果只是缺料报告，<b>不能直接执行</b>。{@code firings} 只按现有库存计算，
 * 当时还不知道缺种子；种子不计入所需数量，相当于借来启动、最后归还。因此种子真正入库后，需要的次数可能更少：请把缺的补进库存，然后重新求解。</p>
 * <p>例如：1 个模板加 7 个钻石得到 2 个模板，需要 1000 个。库存为 0 时，报告 1000 次、种子 1 个、最后有 1001 个；
 * 库存为 1 时，999 次正好得到 1000 个。所以前一种情况列出的材料会多出一次的用量。</p>
 *
 * @param exactCounts       whether {@code firings} are exact execution counts
 * @param firings           exact firing count of every recipe that fires
 * @param externalDemand    material the boundary must deliver, net of the component's own byproducts
 * @param requiredSeed      start-up stock the plan needs before the loop is self-sustaining
 * @param seedShortfall     the part of {@code requiredSeed} the stock cannot cover
 * @param produced          gross production of the plan, byproducts included
 * @param deliverable       what is on hand for every required key once the plan has run
 * @param runs              the plan in compact form; always available
 * @param witness           the recipe of every single firing, only while the plan is at most 100,000 firings long
 * @param startupCandidates alternative start-up seeds; proposals, never sufficiency certificates
 */
public record CyclePlan<K, R>(
    CycleStatus status,
    boolean exactCounts,
    Map<R, BigInteger> firings,
    Map<K, BigInteger> externalDemand,
    Map<K, BigInteger> requiredSeed,
    Map<K, BigInteger> seedShortfall,
    Map<K, BigInteger> produced,
    Map<K, BigInteger> deliverable,
    List<Run<R>> runs,
    List<R> witness,
    List<Diagnostic> diagnostics,
    Metrics metrics,
    List<Map<K, BigInteger>> startupCandidates
) {
    /** Fire {@code recipe} {@code count} times per lap; see {@link RepeatRun} for circuits. */
    public record Run<R>(R recipe, BigInteger count, int repeatWidth, BigInteger repetitions) implements RepeatRun {}

    /** {@code code} is the solver's diagnostic code name, for example {@code SEED_SHORTFALL}. */
    public record Diagnostic(String code, String message) {}

    /** Search statistics of the solve. */
    public record Metrics(
        int relevantKeys,
        int transitions,
        long statesVisited,
        long statesExpanded,
        int witnessLength,
        int seedLadderSteps,
        boolean stateBudgetExhausted,
        boolean firingDepthTruncated,
        boolean amountOverflowTruncated,
        long greedyCandidates,
        long lookaheadNodes,
        long heuristicMacroSteps,
        boolean heuristicBudgetExhausted
    ) {
        public boolean truncated() {
            return stateBudgetExhausted || firingDepthTruncated || amountOverflowTruncated;
        }
    }
}
