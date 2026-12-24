package com.y271727uy.computatio.algorithm.implicatio;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Discovers a graph backwards from its targets, asking for the producers of one node at a time, breadth first.
 *
 * <p>Whatever has not been asked about is unknown, which is different from absent. {@link #answer} keeps them apart
 * by also trying the most favourable case, in which every such node can be had.</p>
 */
public final class BackwardExploration<N, E> {
    @FunctionalInterface
    public interface Sink<N, E> {
        void edge(E value, Collection<? extends Collection<? extends N>> inputs, Collection<? extends N> outputs);
    }

    @FunctionalInterface
    public interface Source<N, E> {
        void producing(N node, Sink<N, E> sink);
    }

    public enum Answer { REACHABLE, UNREACHABLE, UNKNOWN }

    private final Source<N, E> source;
    private final ImplicationGraph<N, E> graph = new ImplicationGraph<>();
    // An edge with several outputs is offered once for each of them.
    private final Set<E> known = Collections.newSetFromMap(new IdentityHashMap<>());
    private final ArrayDeque<Integer> queue = new ArrayDeque<>();
    private final BitSet queued = new BitSet();
    private final BitSet asked = new BitSet();

    public BackwardExploration(Collection<? extends N> targets, Source<N, E> source) {
        this.source = source;
        for (N target : targets) enqueue(graph.id(Objects.requireNonNull(target, "target")));
    }

    /** Asks about at most {@code maxNodes} more nodes. True once nothing is left to ask. */
    public boolean expand(int maxNodes) {
        for (int i = 0; i < maxNodes && !queue.isEmpty(); i++) {
            // If the source throws, the node stays in line and may be asked about again.
            int node = queue.peek();
            source.producing(graph.nodes.get(node), this::add);
            queue.poll();
            asked.set(node);
        }
        return queue.isEmpty();
    }

    private void add(E value, Collection<? extends Collection<? extends N>> inputs, Collection<? extends N> outputs) {
        Objects.requireNonNull(value, "value");
        if (known.contains(value)) return;
        int edge = graph.add(value, inputs, outputs);
        known.add(value);
        for (int[] options : graph.inputs(edge)) for (int option : options) enqueue(option);
    }

    private void enqueue(int node) {
        if (queued.get(node)) return;
        queued.set(node);
        queue.add(node);
    }

    public boolean complete() { return queue.isEmpty(); }

    public int askedCount() { return asked.cardinality(); }

    public ImplicationGraph<N, E> snapshot() { return graph.copy(); }

    public Answer answer(N target, Collection<? extends N> starts) {
        if (graph.reach(starts).contains(target)) return Answer.REACHABLE;
        Integer id = graph.find(target);
        if (id == null || !asked.get(id)) return Answer.UNKNOWN;
        if (queue.isEmpty()) return Answer.UNREACHABLE;
        List<N> hopeful = new ArrayList<>(starts);
        for (int n = asked.nextClearBit(0); n < graph.nodeCount(); n = asked.nextClearBit(n + 1)) hopeful.add(graph.nodes.get(n));
        return graph.reach(hopeful).contains(target) ? Answer.UNKNOWN : Answer.UNREACHABLE;
    }
}
