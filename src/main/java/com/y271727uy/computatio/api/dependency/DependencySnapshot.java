package com.y271727uy.computatio.api.dependency;

import com.y271727uy.computatio.algorithm.dependency.DependencyGraph;

/**
 * Immutable dependencies that any number of threads may query; see {@link DependencyView} for the queries. Prepare the
 * next version in a {@link #mutableCopy} and publish its snapshot, or drop the copy to stay with this version.
 */
public final class DependencySnapshot<N> extends DependencyView<N> {
    DependencySnapshot(DependencyGraph<N> graph) {
        super(graph);
    }

    /** An independent editable copy, in time proportional to the number of edges. */
    public DependencyIndex<N> mutableCopy() {
        return new DependencyIndex<>(graph.copy());
    }
}
