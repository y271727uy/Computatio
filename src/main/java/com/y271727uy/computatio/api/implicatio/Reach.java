package com.y271727uy.computatio.api.implicatio;

import com.y271727uy.computatio.algorithm.implicatio.ForwardReach;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What can be had from a set of starting nodes, if amounts do not matter. Immutable, and all collections are unmodifiable.
 *
 * <p>中文：从一组起始节点出发能得到什么（不考虑数量）。对象不可变，所有集合都不可修改。</p>
 */
public final class Reach<N, E> {
    private final ForwardReach<N, E> reach;

    Reach(ForwardReach<N, E> reach) {
        this.reach = reach;
    }

    /**
     * An edge which cannot fire. {@code inputs} are the positions of its inputs without any reachable option.
     *
     * <p>中文：无法执行的边。{@code inputs} 是其中没有任何可得选项的输入的位置（从 0 开始）。</p>
     */
    public record Blocked<E>(E edge, List<Integer> inputs) {}

    /**
     * Whether a node can be had.
     *
     * <p>中文：某个节点能否得到。</p>
     */
    public boolean contains(N node) { return reach.contains(node); }

    /**
     * The starting nodes, then the others in the order they became available.
     *
     * <p>中文：先是起始节点，其余按变为可得的先后排列。</p>
     */
    public Set<N> nodes() { return reach.nodes(); }

    /**
     * Every edge that can fire, in an order in which each finds its inputs available. A view that keeps the graph in memory.
     *
     * <p>中文：所有能执行的边，按每条边执行时输入都已可得的顺序排列。它是视图，会使整张图留在内存中。</p>
     */
    public List<E> edges() { return reach.edges(); }

    /**
     * Edges which lead to {@code target}, each once and in executable order. Empty list for a starting node, empty
     * optional if it cannot be had. One valid route, neither the shortest nor the cheapest; see {@link Pricing} for that.
     *
     * <p>中文：通向 {@code target} 的边，每条一次，按可执行的顺序排列。起始节点返回空列表，得不到时返回空的 Optional。只是一条有效路线，
     * 既不是最短也不是最便宜的；需要便宜的请看 {@link Pricing}。</p>
     */
    public Optional<List<E>> route(N target) { return reach.route(target); }

    /**
     * Every edge that cannot fire, in the order the edges were added.
     *
     * <p>中文：所有无法执行的边，按加入的顺序排列。</p>
     */
    public List<Blocked<E>> blocked() {
        return reach.blocked().stream().map(each -> new Blocked<>(each.edge(), each.inputs())).toList();
    }
}
