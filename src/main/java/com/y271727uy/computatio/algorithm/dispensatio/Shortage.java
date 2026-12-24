package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;
import com.y271727uy.computatio.algorithm.graph.StronglyConnected;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds an addition to the stock with which the demand can be met: solves the same problem with sources for
 * everything that no process yields. Where only a loop yields something, it first gets what sets the loop going.
 */
public final class Shortage {
    private Shortage() {
    }

    /** Null if none was found. */
    public static <N, P> Map<N, PlannerAmount> of(Model<N, P> original, long maxEffort) {
        var model = original.free();
        int nodes = model.nodes.size(), known = model.processes.size();
        var graph = model.graph();
        var targets = new ArrayList<Integer>();
        var starts = new HashSet<Integer>();
        for (int n = 0; n < nodes; n++) {
            if (model.demand[n].compareTo(model.stock[n]) > 0) targets.add(n);
            if (model.stock[n].signum() > 0) starts.add(n);
        }
        var closure = graph.closure(targets);
        var yielded = new HashSet<Integer>();
        for (int p : closure.edges()) yielded.addAll(Model.boxed(model.processes.get(p).outputs()));
        for (int n : closure.nodes()) if (!yielded.contains(n)) {
            model.source(n, 1);
            starts.add(n);
        }

        var seeds = new ArrayList<Integer>();
        for (var reach = graph.reach(starts); !reach.nodes().containsAll(targets); reach = graph.reach(starts)) {
            Integer best = null;
            int most = -1;
            for (int candidate : candidates(model, closure.edges(), reach.nodes(), targets)) {
                starts.add(candidate);
                int size = graph.reach(starts).nodes().size();
                starts.remove(candidate);
                if (size > most) {
                    most = size;
                    best = candidate;
                }
            }
            if (best == null) return null;
            seeds.add(best);
            starts.add(best);
        }
        var added = new PlannerAmount[nodes];
        Arrays.fill(added, PlannerAmount.ZERO);
        for (int seed : seeds) {
            added[seed] = smallestUse(model, closure.edges(), seed);
            model.stock[seed] = model.stock[seed].add(added[seed]);
        }

        // If the loops do not grow, only more of the same helps.
        for (int attempt = 0; attempt < 2; attempt++) {
            var solver = new AllotmentSolver<>(model, maxEffort, maxEffort, false);
            while (solver.step()) { }
            if (solver.status() == AllotmentSolver.Status.SOLVED) {
                solver.executions().forEach((p, times) -> {
                    if (p < known) return;
                    int node = model.processes.get(p).outputs()[0];
                    added[node] = added[node].add(times);
                });
                return model.named(added);
            }
            if (seeds.isEmpty()) return null;
            for (int seed : seeds) model.source(seed, 1000);
        }
        return null;
    }

    /** Unreached nodes on loops; demanded ones only if there are no others. */
    private static List<Integer> candidates(Model<?, ?> model, List<Integer> edges, Set<Integer> reached, List<Integer> targets) {
        var graph = new java.util.TreeMap<Integer, Set<Integer>>();
        for (int p : edges) {
            var process = model.processes.get(p);
            for (int output : process.outputs()) if (!reached.contains(output)) for (int[] options : process.options()) for (int option : options) {
                if (!reached.contains(option)) graph.computeIfAbsent(output, x -> new HashSet<>()).add(option);
            }
        }
        var result = new ArrayList<Integer>();
        for (var group : StronglyConnected.components(graph.keySet(), n -> graph.getOrDefault(n, Set.of()), () -> { })) {
            if (group.size() > 1 || graph.getOrDefault(group.get(0), Set.of()).contains(group.get(0))) result.addAll(group);
        }
        result.sort(null);
        var others = result.stream().filter(n -> !targets.contains(n)).toList();
        return others.isEmpty() ? result : others;
    }

    private static PlannerAmount smallestUse(Model<?, ?> model, List<Integer> edges, int node) {
        PlannerAmount least = null;
        for (int p : edges) {
            var process = model.processes.get(p);
            for (int s = 0; s < process.needs().length; s++) for (int option : process.options()[s]) {
                if (option == node) least = least == null ? process.needs()[s] : least.min(process.needs()[s]);
            }
        }
        return least == null ? PlannerAmount.ONE : least;
    }
}
