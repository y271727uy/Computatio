package com.y271727uy.computatio.api.implicatio;

import com.y271727uy.computatio.algorithm.implicatio.BackwardExploration;

import java.util.Collection;
import java.util.Objects;

/**
 * Discovers a hypergraph on demand, backwards from the targets, when reading all of it would take too long. The work
 * can be spread over several calls of {@link #expand}, and questions may be asked in between.
 *
 * <pre>{@code
 * var exploration = new Exploration<Item, Recipe>(List.of(target), (item, sink) -> {
 *     for (Recipe recipe : recipesFor(item)) sink.edge(recipe, recipe.inputs(), recipe.outputs());
 * });
 * while (exploration.answer(target, stock) == Answer.UNKNOWN && !exploration.expand(100)) { }
 * }</pre>
 * <p><b>Limits:</b> like {@link Implicatio}, this ignores amounts. Asking works on all that has been discovered, so do not
 * ask after every single node.</p>
 * <p>Mutable and not thread-safe. Use {@link #graph} to hand the result to other threads.</p>
 *
 * <p>中文：整张图读入太慢时，从目标往回按需发现。工作可以分多次 {@link #expand} 完成，中间随时可以提问，用法见上面的示例。
 * <b>限制：</b>与 {@link Implicatio} 一样不考虑数量；每次提问都会查看已发现的全部内容，不要每展开一个节点就问一次。
 * 对象可变，非线程安全；要交给其他线程，请用 {@link #graph}。</p>
 */
public final class Exploration<N, E> {
    /**
     * Supplies the edges which yield a node.
     *
     * <p>中文：提供能产出某个节点的边。</p>
     */
    @FunctionalInterface
    public interface Source<N, E> {
        /**
         * Passes every edge yielding {@code node} to {@code sink}. An edge with several outputs may be passed once for
         * each of them, and is recognised by the identity of its value. So pass the same object each time, not an equal one.
         *
         * <p><b>Risk:</b> an edge that is left out here can make {@link Answer#UNREACHABLE} wrong.</p>
         *
         * <p>中文：把产出 {@code node} 的每条边都交给 {@code sink}。有多个产物的边可以为每个产物各交一次，靠值的对象身份识别，
         * 因此每次都要传同一个对象，而不只是相等的对象。<b>风险：</b>这里漏掉的边会使 {@link Answer#UNREACHABLE} 出错。</p>
         */
        void producing(N node, EdgeSink<N, E> sink);
    }

    /**
     * What can be told from the parts discovered so far.
     *
     * <p>中文：根据目前已发现的部分能得出的结论。</p>
     */
    public enum Answer {
        /**
         * Proven, whatever remains undiscovered.
         *
         * <p>中文：已证明能得到，与尚未发现的部分无关。</p>
         */
        REACHABLE,
        /**
         * Proven, whatever remains undiscovered.
         *
         * <p>中文：已证明不能得到，与尚未发现的部分无关。</p>
         */
        UNREACHABLE,
        /**
         * Depends on parts of the graph which have not been discovered.
         *
         * <p>中文：取决于图中尚未发现的部分。</p>
         */
        UNKNOWN
    }

    private final BackwardExploration<N, E> exploration;

    /**
     * Prepares an exploration. The source is not asked before {@link #expand}.
     *
     * <p>中文：准备探索。在调用 {@link #expand} 之前不会询问 source。</p>
     */
    public Exploration(Collection<? extends N> targets, Source<N, E> source) {
        Objects.requireNonNull(source, "source");
        exploration = new BackwardExploration<>(targets, (node, sink) -> source.producing(node, sink::edge));
    }

    /**
     * Asks the source about at most {@code maxNodes} more nodes. True once the graph is {@link #complete}.
     *
     * <p>中文：最多再向 source 询问 {@code maxNodes} 个节点。图已 {@link #complete} 时返回 true。</p>
     */
    public boolean expand(int maxNodes) {
        if (maxNodes < 0) throw new IllegalArgumentException("maxNodes cannot be negative");
        return exploration.expand(maxNodes);
    }

    /**
     * True if everything the targets may depend on has been discovered.
     *
     * <p>中文：目标可能依赖的一切是否都已发现。</p>
     */
    public boolean complete() { return exploration.complete(); }

    /**
     * How many nodes the source has been asked about.
     *
     * <p>中文：已向 source 询问过多少个节点。</p>
     */
    public int askedCount() { return exploration.askedCount(); }

    /**
     * Whether {@code target} can be had from {@code starts}, as far as this can be told by now.
     *
     * <p>中文：就目前所知，能否从 {@code starts} 得到 {@code target}。</p>
     */
    public Answer answer(N target, Collection<? extends N> starts) {
        return Answer.valueOf(exploration.answer(target, starts).name());
    }

    /**
     * A copy of what has been discovered so far. Unless {@link #complete}, a missing route proves nothing.
     *
     * <p>中文：目前已发现内容的副本。在 {@link #complete} 之前，其中找不到路线并不说明什么。</p>
     */
    public Implicatio<N, E> graph() { return new Implicatio<>(exploration.snapshot()); }
}
