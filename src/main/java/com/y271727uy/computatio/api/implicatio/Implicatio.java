package com.y271727uy.computatio.api.implicatio;

import com.y271727uy.computatio.algorithm.implicatio.ImplicationGraph;
import com.y271727uy.computatio.algorithm.implicatio.RoutePricing;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * An immutable directed hypergraph. An edge needs one option out of <em>every</em> input, and then yields
 * <em>all</em> of its outputs. An edge without inputs is always available; an input without options never is.
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * var builder = Implicatio.<String, String>builder();
 * builder.edge("smelting", List.of(List.of("ore"), List.of("coal", "charcoal")), List.of("ingot"));
 * var graph = builder.build();
 * graph.reach(List.of("ore", "coal")).contains("ingot");                       // true
 * graph.prices(Map.of("ore", 5.0, "coal", 1.0), (edge, in, out) -> 1 + Arrays.stream(in).sum())
 *     .price("ingot");                                                         // 7
 * }</pre>
 *
 * <h2>Limits and risks</h2>
 * <ul>
 *   <li>Nothing is counted or used up: this tells whether something can be had at all, not how much of it. A yes is
 *   therefore no promise that the amounts suffice, while a no holds for any amounts.</li>
 *   <li>Nodes need stable {@code equals}/{@code hashCode}. Edge values are only handed back, never compared.</li>
 *   <li>Reach and closure take time linear in the size of the graph; prices may take longer. All use no recursion and
 *   return results in a reproducible order. Thread-safe.</li>
 * </ul>
 *
 * <h2>中文</h2>
 * <p>不可变的有向超图。一条边的<em>每项</em>输入都需要满足其中一个选项，然后产出<em>全部</em>产物。没有输入的边总是可用；没有选项的输入永远无法满足。
 * 用法见上面的示例。</p>
 * <p><b>限制与风险：</b></p>
 * <ul>
 *   <li>不计数，也不消耗：只回答“能不能得到”，不回答“能得到多少”。因此“能”不保证数量足够，而“不能”对任何数量都成立。</li>
 *   <li>节点需要稳定的 {@code equals}/{@code hashCode}。边的值只会原样交还，不会比较。</li>
 *   <li>可达性和依赖范围的耗时与图的大小成正比，算价可能更久。都不使用递归，结果顺序可重现。线程安全。</li>
 * </ul>
 */
public final class Implicatio<N, E> {
    private final ImplicationGraph<N, E> graph;

    Implicatio(ImplicationGraph<N, E> graph) {
        this.graph = graph;
    }

    /**
     * What {@link #closure} found: targets first, then the rest breadth first. Both are unmodifiable.
     *
     * <p>中文：{@link #closure} 的结果：先是目标，其余按广度优先排列。两者都不可修改。</p>
     *
     * @param nodes the targets and all they may depend on（目标及其可能依赖的全部节点）
     * @param edges every edge that may contribute（所有可能用到的边）
     */
    public record Closure<N, E>(Set<N> nodes, List<E> edges) {}

    /**
     * Starts collecting edges.
     *
     * <p>中文：开始收集边。</p>
     */
    public static <N, E> Builder<N, E> builder() {
        return new Builder<>();
    }

    /**
     * How many different nodes the edges mention.
     *
     * <p>中文：各条边一共提到多少个不同的节点。</p>
     */
    public int nodeCount() { return graph.nodeCount(); }

    /**
     * How many edges there are. Equal ones count separately.
     *
     * <p>中文：边的数量。相同的边分别计数。</p>
     */
    public int edgeCount() { return graph.edgeCount(); }

    /**
     * Everything that can be had from {@code starts}, if amounts do not matter.
     *
     * <p>中文：从 {@code starts} 出发能得到的一切（不考虑数量）。</p>
     */
    public Reach<N, E> reach(Collection<? extends N> starts) {
        return new Reach<>(graph.reach(starts));
    }

    /**
     * The cheapest way to have each node, given what the starting nodes cost. See {@link EdgePrice} for what a price
     * may be, and {@link Pricing} for how good the answer is: it is an estimate, calculated in doubles.
     *
     * <p>中文：已知起始节点的价格，求得到每个节点最便宜的方式。价格函数的要求见 {@link EdgePrice}，结果有多可靠见
     * {@link Pricing}：它是用 double 算出的估价。</p>
     *
     * @throws IllegalArgumentException if a price is negative or not a number（价格为负或不是数）
     */
    public Pricing<N, E> prices(Map<? extends N, Double> starts, EdgePrice<? super N, ? super E> price) {
        Objects.requireNonNull(price, "price");
        return new Pricing<>(RoutePricing.of(graph, null, starts, price::of));
    }

    /**
     * Like {@link #prices(Map, EdgePrice)}, but only for {@code targets} and what they may depend on, which saves time
     * in a large graph. Asking the result about any other node throws {@link IllegalArgumentException}.
     *
     * <p>中文：同 {@link #prices(Map, EdgePrice)}，但只计算 {@code targets} 及其可能依赖的部分，图很大时更省时间。
     * 向结果查询其他节点会抛出 {@link IllegalArgumentException}。</p>
     */
    public Pricing<N, E> prices(Collection<? extends N> targets, Map<? extends N, Double> starts,
            EdgePrice<? super N, ? super E> price) {
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(price, "price");
        return new Pricing<>(RoutePricing.of(graph, targets, starts, price::of));
    }

    /**
     * Everything {@code targets} may depend on, whichever options are chosen. Includes what cannot be had at all.
     *
     * <p>中文：无论选择哪些选项，{@code targets} 可能依赖的一切，其中也包括根本得不到的东西。</p>
     */
    public Closure<N, E> closure(Collection<? extends N> targets) {
        var closure = graph.closure(targets);
        return new Closure<>(closure.nodes(), closure.edges());
    }

    /**
     * Collects edges. May be reused after {@link #build}, which copies what has been collected. Not thread-safe.
     *
     * <p>中文：收集边。{@link #build} 会复制已收集的内容，之后可以继续使用。非线程安全。</p>
     */
    public static final class Builder<N, E> implements EdgeSink<N, E> {
        private final ImplicationGraph<N, E> graph = new ImplicationGraph<>();

        private Builder() {
        }

        @Override
        public void edge(E value, Collection<? extends Collection<? extends N>> inputs, Collection<? extends N> outputs) {
            graph.add(Objects.requireNonNull(value, "value"), inputs, outputs);
        }

        /**
         * The graph of all edges so far.
         *
         * <p>中文：由目前全部的边组成的图。</p>
         */
        public Implicatio<N, E> build() {
            return new Implicatio<>(graph.copy());
        }
    }
}
