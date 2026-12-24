package com.y271727uy.computatio.api.dispensatio;

/**
 * What matters more while solving. Plans and proofs are equally exact either way; what differs is how much a plan costs.
 *
 * <p>中文：求解时更看重什么。两种方式给出的方案和证明同样精确，<b>区别只在方案的成本</b>。</p>
 */
public enum Strategy {
    /**
     * Compares costs and goes on improving the first plan for a while. The default.
     *
     * <p>The first plan is found by looking at a part of the problem only, with prices calculated in doubles and as if
     * stock were free until it runs out. On random test problems it cost 0 to 0.4 % more on average than the final one if
     * the stock was ample, and 7 % if containers that come back were scarce, up to 2.3 times as much. So it is fine to show,
     * but call {@link Solver#solve} before relying on its cost.</p>
     *
     * <p>中文：比较成本，并在得到第一个方案后继续优化一段时间。这是默认方式。第一个方案只看题目的一部分，用 double 估价，并把库存当作用完之前免费。
     * 在随机测试题上，库存充足时它平均比最终方案贵 0～0.4%；可返还的容器紧缺时平均贵 7%，最坏是 2.3 倍。先显示出来没有问题，但要以成本为准时，请先调用
     * {@link Solver#solve}。</p>
     */
    CHEAP,
    /**
     * Stops at the first plan, whatever it costs. Prefers processes whose inputs are at hand, then those that were added
     * first, without comparing costs or looking at the whole problem. Where that leads nowhere, goes on like
     * {@link #CHEAP} until there is a plan.
     *
     * <p><b>Risk:</b> plans can cost many times as much as necessary. On random test problems, where the order of processes
     * means nothing, they cost 2.5 to 5 times as much on average with things that come back, and 33 times with many
     * interchangeable options; the worst cost over 500 times as much. {@link Solver#lowerBound} is often 0, so there is no
     * warning. Use this only if any plan will do, or if processes are added best first. To save time without this risk,
     * use {@link #CHEAP} and stop after {@link Solver#findPlan}.</p>
     *
     * <p>中文：得到第一个方案就停，不管成本。优先选输入现成的工序，其次选先加入的，不比较成本，也不看整道题。走不通时会像 {@link #CHEAP}
     * 那样继续，直到有方案。</p>
     * <p><b>风险：</b>方案可能比必要的贵很多倍。在工序顺序没有意义的随机测试题上，有返还物时平均贵 2.5～5 倍，可互换选项很多时平均贵 33 倍，
     * 最坏超过 500 倍。{@link Solver#lowerBound} 往往是 0，所以不会有任何提示。只有“有方案就行”，或者工序已按优劣排好顺序时才用它。
     * 想省时间又不想冒这个险，请用 {@link #CHEAP} 并在 {@link Solver#findPlan} 之后停下。</p>
     */
    QUICK
}
