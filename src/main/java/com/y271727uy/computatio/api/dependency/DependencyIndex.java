package com.y271727uy.computatio.api.dependency;

import com.y271727uy.computatio.algorithm.dependency.DependencyGraph;

import java.util.Collection;
import java.util.Objects;

/**
 * Records what each node depends on and answers what a change affects; see {@link DependencyView} for the queries.
 *
 * <p>Mutable and not thread-safe: {@link #dependenciesOf} and {@link #dependentsOf} return live views. Hand other
 * threads a {@link #snapshot}.</p>
 *
 * <p>There is deliberately no way to remove a node together with the edges that point to it. Its dependents still
 * depend on it, and would no longer be found by {@link #affectedBy} if it came back. Clear the node's own
 * dependencies, and let its dependents replace theirs when they are recomputed.</p>
 */
public final class DependencyIndex<N> extends DependencyView<N> {
    public DependencyIndex() {
        this(new DependencyGraph<>());
    }

    DependencyIndex(DependencyGraph<N> graph) {
        super(graph);
    }

    /** Replaces everything {@code node} directly depends on; an empty collection clears it. */
    public void setDependencies(N node, Collection<? extends N> dependencies) {
        Objects.requireNonNull(dependencies, "dependencies");
        graph.setDependencies(node, dependencies);
    }

    /** The current dependencies as an immutable copy, in time proportional to the number of edges. */
    public DependencySnapshot<N> snapshot() {
        return new DependencySnapshot<>(graph.copy());
    }
}
