package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resolves per-output competing priorities among processes yielding the same demanded node.
 *
 * <p>Priority only compares processes that net-produce the same demanded node; sole producers of a node and
 * unrequested byproducts do not receive priority penalties. Higher-priority processes strictly dominate lower-priority
 * alternatives regardless of chain depth or yield, while equal-priority processes are ranked by their {@code cost}.</p>
 */
final class Priorities {
    private static final long MAX_YIELD_FACTOR = 100_000L;
    private static final long MAX_PENALTY_COST = 1_000_000_000_000L;
    private static final int MAX_DEPTH_BONUS_LEVEL = 64;

    private Priorities() {
    }

    static final class Analysis {
        static final Analysis NONE = new Analysis(0, new int[0], new long[0]);

        private final int maxRelRank;
        private final int[] relRank;
        private final long[] weightedCosts;

        Analysis(int maxRelRank, int[] relRank, long[] weightedCosts) {
            this.maxRelRank = maxRelRank;
            this.relRank = relRank;
            this.weightedCosts = weightedCosts;
        }

        int maxRelRank() { return maxRelRank; }

        Set<Integer> excludedAboveTier(int maxTier) {
            var excluded = new HashSet<Integer>();
            for (int p = 0; p < relRank.length; p++) {
                if (relRank[p] > maxTier) excluded.add(p);
            }
            return excluded;
        }

        <N, P> Model<N, P> weightedModel(Model<N, P> original) {
            return original.withCosts(weightedCosts);
        }
    }

    static <N, P> Analysis analyze(Model<N, P> model) {
        if (!model.hasDifferentPriorities()) return Analysis.NONE;
        int nodeCount = model.nodes.size();
        int procCount = model.processes.size();
        if (nodeCount == 0 || procCount < 2) return Analysis.NONE;

        var targets = new ArrayList<Integer>();
        for (int n = 0; n < nodeCount; n++) {
            if (model.demand[n].compareTo(model.stock[n]) > 0) targets.add(n);
        }
        if (targets.isEmpty()) return Analysis.NONE;

        // Collect net-positive producers per node so 1:1 returned catalysts do not compete with real producers.
        @SuppressWarnings("unchecked")
        List<Integer>[] producers = new List[nodeCount];
        for (int p = 0; p < procCount; p++) {
            var proc = model.processes.get(p);
            for (int out : proc.outputs()) {
                if (Allotment.net(proc, out).signum() > 0) {
                    if (producers[out] == null) producers[out] = new ArrayList<>(2);
                    producers[out].add(p);
                }
            }
        }

        // Backward BFS from targets to identify demanded nodes and shortest distance from any target.
        // Unrequested byproducts stay at depth -1 and never mask a lower-priority recipe.
        int[] depth = new int[nodeCount];
        Arrays.fill(depth, -1);
        var queue = new ArrayDeque<Integer>(targets.size());
        for (int t : targets) {
            depth[t] = 0;
            queue.add(t);
        }
        while (!queue.isEmpty()) {
            int cur = queue.poll();
            int nextDepth = depth[cur] + 1;
            var prods = producers[cur];
            if (prods == null) continue;
            for (int p : prods) {
                for (int[] options : model.processes.get(p).options()) {
                    for (int opt : options) {
                        if (depth[opt] < 0) {
                            depth[opt] = nextDepth;
                            queue.add(opt);
                        }
                    }
                }
            }
        }

        // For each demanded node with competing priorities, map priority -> relative rank (0 = highest).
        Map<Integer, Map<Integer, Integer>> rankByNode = null;
        for (int n = 0; n < nodeCount; n++) {
            if (depth[n] < 0) continue;
            var prods = producers[n];
            if (prods == null || prods.size() < 2) continue;
            int firstPrio = model.processes.get(prods.get(0)).priority();
            boolean diff = false;
            for (int i = 1; i < prods.size(); i++) {
                if (model.processes.get(prods.get(i)).priority() != firstPrio) {
                    diff = true;
                    break;
                }
            }
            if (!diff) continue;
            var distinct = new ArrayList<Integer>(prods.size());
            for (int p : prods) {
                int prio = model.processes.get(p).priority();
                if (!distinct.contains(prio)) distinct.add(prio);
            }
            distinct.sort(Comparator.reverseOrder());
            var rankMap = new HashMap<Integer, Integer>(distinct.size() * 2);
            for (int r = 0; r < distinct.size(); r++) rankMap.put(distinct.get(r), r);
            if (rankByNode == null) rankByNode = new HashMap<>();
            rankByNode.put(n, rankMap);
        }

        if (rankByNode == null) return Analysis.NONE;

        int[] relRank = new int[procCount];
        int[] minDepth = new int[procCount];
        long[] maxYield = new long[procCount];
        int maxRelRank = 0;
        long maxTier0Cost = 1L;
        PlannerAmount yieldCap = PlannerAmount.of(MAX_YIELD_FACTOR);

        for (int p = 0; p < procCount; p++) {
            var proc = model.processes.get(p);
            int bestRank = Integer.MAX_VALUE;
            int bestDepth = MAX_DEPTH_BONUS_LEVEL;
            long bestYield = 1L;
            boolean matched = false;

            int[] outputs = proc.outputs();
            for (int o = 0; o < outputs.length; o++) {
                int out = outputs[o];
                if (depth[out] < 0) continue;
                var net = Allotment.net(proc, out);
                if (net.signum() <= 0) continue;
                matched = true;
                if (depth[out] < bestDepth) bestDepth = depth[out];
                long y = net.compareTo(yieldCap) >= 0 ? MAX_YIELD_FACTOR : Math.max(1L, net.toBigInteger().longValue());
                if (y > bestYield) bestYield = y;
                var rankMap = rankByNode.get(out);
                int r = rankMap != null ? rankMap.getOrDefault(proc.priority(), 0) : 0;
                if (r < bestRank) bestRank = r;
            }

            int r = matched && bestRank != Integer.MAX_VALUE ? bestRank : 0;
            relRank[p] = r;
            minDepth[p] = bestDepth;
            maxYield[p] = bestYield;
            if (r > maxRelRank) maxRelRank = r;
            if (r == 0 && proc.cost() > maxTier0Cost) maxTier0Cost = proc.cost();
        }

        if (maxRelRank == 0) return Analysis.NONE;

        long baseScale = Math.max(1L, Math.min(maxTier0Cost, 10_000L));
        long tier1Base = Math.max(100_000L, Math.min(10_000_000L, baseScale * 1_000L));
        long tier1DepthStep = tier1Base / 10L;
        long tier2Base = Math.max(100_000_000L, Math.min(1_000_000_000L, tier1Base * 1_000L));
        long tier2DepthStep = tier2Base / 100L;

        long[] weightedCosts = new long[procCount];
        for (int p = 0; p < procCount; p++) {
            long origCost = model.processes.get(p).cost();
            int r = relRank[p];
            if (r <= 0) {
                weightedCosts[p] = origCost;
                continue;
            }
            int depthBonus = Math.max(0, MAX_DEPTH_BONUS_LEVEL - minDepth[p]);
            long perUnit;
            if (r == 1) {
                perUnit = tier1Base + (long) depthBonus * tier1DepthStep;
            } else if (r == 2) {
                perUnit = tier2Base + (long) depthBonus * tier2DepthStep;
            } else {
                perUnit = 10_000_000_000L;
            }
            long y = maxYield[p];
            long scaled = perUnit > MAX_PENALTY_COST / y ? MAX_PENALTY_COST : perUnit * y;
            weightedCosts[p] = Math.max(origCost, Math.min(MAX_PENALTY_COST, scaled));
        }

        return new Analysis(maxRelRank, relRank, weightedCosts);
    }
}
