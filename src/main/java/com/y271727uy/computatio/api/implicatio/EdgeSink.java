package com.y271727uy.computatio.api.implicatio;

import java.util.Collection;

/**
 * Receives the edges of a hypergraph.
 *
 * <p>中文：接收超图的边。</p>
 */
@FunctionalInterface
public interface EdgeSink<N, E> {
    /**
     * Takes an edge. The collections are read at once and not kept.
     *
     * <p>中文：接收一条边。各集合会立即读完，不会保留。</p>
     *
     * @param value   the caller's name for the edge（调用方对边的称呼）
     * @param inputs  what the edge needs; each element lists interchangeable options（边需要什么；每个元素列出一组可互换的选项）
     * @param outputs what the edge yields, all at once（边产出什么，同时全部产出）
     */
    void edge(E value, Collection<? extends Collection<? extends N>> inputs, Collection<? extends N> outputs);
}
