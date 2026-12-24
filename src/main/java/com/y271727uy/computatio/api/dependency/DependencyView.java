package com.y271727uy.computatio.api.dependency;

import com.y271727uy.computatio.algorithm.dependency.DependencyGraph;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The queries shared by the editable {@link DependencyIndex} and the immutable {@link DependencySnapshot}. Cycles are
 * allowed. Nodes are compared by {@code equals} and need no registration: a node without edges simply affects nothing.
 * Returned collections are unmodifiable.
 */
public abstract sealed class DependencyView<N> permits DependencyIndex, DependencySnapshot {
    final DependencyGraph<N> graph;

    DependencyView(DependencyGraph<N> graph) {
        this.graph = graph;
    }

    /** What {@code node} directly depends on. */
    public Set<N> dependenciesOf(N node) {
        return graph.dependencies(node);
    }

    /** What directly depends on {@code node}. */
    public Set<N> dependentsOf(N node) {
        return graph.dependents(node);
    }

    /** Every node that has a dependency or a dependent, in a new set. */
    public Set<N> nodes() {
        return graph.nodes();
    }

    /** True when {@code node} depends on {@code target}, directly or not; on itself only through a cycle. */
    public boolean dependsOn(N node, N target) {
        return graph.dependsOn(node, target);
    }

    /** Every dependency cycle as the group of nodes that depend on each other, or a node that depends on itself. */
    public List<List<N>> cycles() {
        return graph.cycles();
    }

    /** Everything {@code node} depends on, directly or not, without {@code node} itself. */
    public Set<N> allDependenciesOf(N node) {
        return Collections.unmodifiableSet(graph.allDependencies(List.of(node)));
    }

    /** Everything that depends on {@code changed}, directly or not, without {@code changed} itself. */
    public Set<N> affectedBy(N changed) {
        return affectedByAny(List.of(changed));
    }

    /** Everything outside {@code changed} that depends on any of its nodes, directly or not; nearest first. */
    public Set<N> affectedByAny(Collection<? extends N> changed) {
        Objects.requireNonNull(changed, "changed");
        return Collections.unmodifiableSet(graph.allDependents(changed));
    }

    /**
     * The changed nodes and everything they affect, in an order in which to recompute them: each group comes after
     * all groups it depends on. A group with several nodes is a dependency cycle.
     */
    public List<List<N>> updateOrder(Collection<? extends N> changed) {
        Objects.requireNonNull(changed, "changed");
        return Collections.unmodifiableList(graph.updateOrder(changed));
    }
}
