package com.y271727uy.computatio.api.dependency;

import com.y271727uy.computatio.algorithm.dependency.DependencyGraph;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Records what each node depends on and answers what a change affects. Cycles are allowed. Nodes are compared by
 * {@code equals} and need no registration: a node without edges simply affects nothing.
 *
 * <p>Mutable and not thread-safe. Returned collections are unmodifiable; the direct ones are live views.</p>
 */
public final class DependencyIndex<N> {
    private final DependencyGraph<N> graph = new DependencyGraph<>();

    /** Replaces everything {@code node} directly depends on; an empty collection clears it. */
    public void setDependencies(N node, Collection<? extends N> dependencies) {
        Objects.requireNonNull(dependencies, "dependencies");
        graph.setDependencies(node, dependencies);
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
