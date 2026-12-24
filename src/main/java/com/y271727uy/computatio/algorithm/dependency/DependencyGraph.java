package com.y271727uy.computatio.algorithm.dependency;

import com.y271727uy.computatio.algorithm.graph.StronglyConnected;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Mutable dependency edges kept in both directions. Traversals are iterative, so depth is bounded by heap only. */
public final class DependencyGraph<N> {
    private final Map<N, Set<N>> dependencies = new HashMap<>();
    private final Map<N, Set<N>> dependents = new HashMap<>();

    /** An independent copy; it costs time and memory in the number of edges. */
    public DependencyGraph<N> copy() {
        DependencyGraph<N> copy = new DependencyGraph<>();
        dependencies.forEach((node, targets) -> copy.dependencies.put(node, new LinkedHashSet<>(targets)));
        dependents.forEach((node, sources) -> copy.dependents.put(node, new LinkedHashSet<>(sources)));
        return copy;
    }

    public void setDependencies(N node, Collection<? extends N> targets) {
        Objects.requireNonNull(node, "node");
        Set<N> next = new LinkedHashSet<>();
        for (N target : targets) next.add(Objects.requireNonNull(target, "dependency"));
        Set<N> old = next.isEmpty() ? dependencies.remove(node) : dependencies.put(node, next);
        if (old != null) {
            for (N target : old) {
                if (next.contains(target)) continue;
                Set<N> sources = dependents.get(target);
                sources.remove(node);
                if (sources.isEmpty()) dependents.remove(target);
            }
        }
        for (N target : next) dependents.computeIfAbsent(target, ignored -> new LinkedHashSet<>()).add(node);
    }

    public Set<N> dependencies(N node) {
        return Collections.unmodifiableSet(dependencies.getOrDefault(node, Set.of()));
    }

    public Set<N> dependents(N node) {
        return Collections.unmodifiableSet(dependents.getOrDefault(node, Set.of()));
    }

    public Set<N> allDependencies(Collection<? extends N> starts) { return reachable(starts, dependencies, false); }

    public Set<N> allDependents(Collection<? extends N> starts) { return reachable(starts, dependents, false); }

    /** Every node with an edge in either direction. */
    public Set<N> nodes() {
        Set<N> nodes = new LinkedHashSet<>(dependencies.keySet());
        nodes.addAll(dependents.keySet());
        return nodes;
    }

    /** True when a path of at least one edge leads from {@code node} to {@code target}. */
    public boolean dependsOn(N node, N target) {
        Set<N> seen = new HashSet<>();
        ArrayDeque<N> queue = new ArrayDeque<>(List.of(node));
        while (!queue.isEmpty()) {
            for (N next : dependencies.getOrDefault(queue.poll(), Set.of())) {
                if (next.equals(target)) return true;
                if (seen.add(next)) queue.add(next);
            }
        }
        return false;
    }

    /** Strongly connected groups that contain a cycle, including single nodes that depend on themselves. */
    public List<List<N>> cycles() {
        return StronglyConnected.components(dependencies.keySet(),
                node -> dependencies.getOrDefault(node, Set.of()), () -> { }).stream()
                .filter(group -> group.size() > 1 || dependencies(group.get(0)).contains(group.get(0))).toList();
    }

    /** {@code changed} and everything that depends on it, as strongly connected groups, dependencies first. */
    public List<List<N>> updateOrder(Collection<? extends N> changed) {
        Set<N> region = reachable(changed, dependents, true);
        // Tarjan returns a component after everything it can reach, so following dependencies yields them first.
        return StronglyConnected.components(region,
                node -> dependencies.getOrDefault(node, Set.of()).stream().filter(region::contains).toList(),
                () -> { });
    }

    /** Breadth first from {@code starts}, which are part of the result only when {@code includeStarts}. */
    private static <N> Set<N> reachable(Collection<? extends N> starts, Map<N, Set<N>> edges, boolean includeStarts) {
        Set<N> seen = new LinkedHashSet<>(starts);
        ArrayDeque<N> queue = new ArrayDeque<>(seen);
        while (!queue.isEmpty()) {
            for (N next : edges.getOrDefault(queue.poll(), Set.of())) if (seen.add(next)) queue.add(next);
        }
        if (!includeStarts) for (N start : starts) seen.remove(start);
        return seen;
    }
}
