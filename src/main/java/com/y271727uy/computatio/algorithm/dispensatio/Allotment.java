package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;
import com.y271727uy.computatio.algorithm.graph.StronglyConnected;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Whole numbers of executions for approximate shares. Starts from the shares rounded down, makes up for what is
 * missing from the demand towards the stock, and then takes back what turned out to be superfluous.
 */
final class Allotment {
    /** How often a process is wanted, and which part of each input comes from each option. For large numbers also exactly, rounded down. */
    record Share(int process, double times, double[][] parts, PlannerAmount whole, PlannerAmount[][] taken) {
        Share(int process, double times, double[][] parts) { this(process, times, parts, null, null); }
    }

    enum Preference { SHARE, STOCKED, CHEAP }

    private final Model<?, ?> model;
    private final Preference preference;
    private final double[] prices;
    final Map<Integer, Share> shares = new LinkedHashMap<>();
    /** Processes with those that supply others first. */
    final List<Integer> order = new ArrayList<>();
    /** The same, divided into groups of processes which supply each other. */
    List<List<Integer>> groups;
    final Map<Integer, PlannerAmount> times = new HashMap<>();
    final Map<Integer, PlannerAmount[][]> uses = new HashMap<>();
    /** What is left of each node beyond what has to be there at the end. */
    final PlannerAmount[] balance;
    private final Map<Integer, List<Integer>> makers = new HashMap<>();
    private final Map<Integer, Integer> rank = new HashMap<>();
    private final PriorityQueue<Integer> open = new PriorityQueue<>((a, b) -> {
        int byRank = Integer.compare(rank.getOrDefault(b, -1), rank.getOrDefault(a, -1));
        return byRank != 0 ? byRank : Integer.compare(a, b);
    });
    private final boolean[] queued;
    /** Nodes which ran out, and by how much. */
    final Map<Integer, PlannerAmount> missing = new HashMap<>();
    private boolean gaveUp;

    Allotment(Model<?, ?> model, PlannerAmount[] required, List<Share> wanted, boolean fromShares, Preference preference, double[] prices) {
        this.model = model;
        this.preference = preference;
        this.prices = prices;
        int nodes = model.nodes.size();
        balance = new PlannerAmount[nodes];
        queued = new boolean[nodes];
        for (int n = 0; n < nodes; n++) balance[n] = model.stock[n].subtract(required[n]);
        for (Share share : wanted) {
            int p = share.process;
            shares.put(p, share);
            times.put(p, PlannerAmount.ZERO);
            var used = new PlannerAmount[share.parts.length][];
            for (int s = 0; s < used.length; s++) {
                used[s] = new PlannerAmount[share.parts[s].length];
                Arrays.fill(used[s], PlannerAmount.ZERO);
            }
            uses.put(p, used);
            for (int output : model.processes.get(p).outputs()) makers.computeIfAbsent(output, x -> new ArrayList<>()).add(p);
        }
        group();
        for (var group : groups) order.addAll(group);
        for (int i = 0; i < order.size(); i++) for (int output : model.processes.get(order.get(i)).outputs()) rank.put(output, i);
        if (fromShares) for (int p : order) {
            var share = shares.get(p);
            if (share.whole != null) {
                if (share.whole.signum() > 0) execute(p, share.whole, share.taken);
                continue;
            }
            double whole = Math.floor(shares.get(p).times + 1e-7);
            if (whole >= 1) execute(p, amount(whole));
        }
        for (int n = 0; n < nodes; n++) check(n);
        fill();
        if (!complete()) return;
        for (int i = order.size() - 1; i >= 0; i--) reduce(order.get(i));
        group();
    }

    private void group() { groups = StronglyConnected.components(shares.keySet(), this::suppliers, () -> { }); }

    /** Equal for allotments with the same executions. */
    Object identity() {
        var result = new HashMap<Integer, List<Object>>();
        times.forEach((p, count) -> {
            if (count.signum() > 0) result.put(p, List.of(count, Arrays.stream(uses.get(p)).map(List::of).toList()));
        });
        return result;
    }

    boolean complete() { return missing.isEmpty() && !gaveUp; }

    PlannerAmount cost() {
        var sum = PlannerAmount.ZERO;
        for (var each : times.entrySet()) sum = sum.add(each.getValue().multiply(model.processes.get(each.getKey()).cost()));
        return sum;
    }

    private static PlannerAmount amount(double whole) {
        return whole < 1e18 ? PlannerAmount.of((long) whole) : PlannerAmount.of(Model.whole(whole));
    }

    private List<Integer> suppliers(int p) {
        var result = new ArrayList<Integer>();
        var process = model.processes.get(p);
        for (int s = 0; s < process.options().length; s++) for (int k = 0; k < process.options()[s].length; k++) {
            if (shares.get(p).parts[s][k] > 0 || uses.get(p)[s][k].signum() > 0) result.addAll(makers.getOrDefault(process.options()[s][k], List.of()));
        }
        return result;
    }

    private void check(int node) {
        if (balance[node].signum() >= 0 || queued[node]) return;
        queued[node] = true;
        open.add(node);
    }

    private void fill() {
        // Several times what any success was seen to take. Beyond that, making up for one thing uses up another.
        long left = 1_000 + 10L * order.size();
        while (!open.isEmpty()) {
            if (--left < 0) {
                gaveUp = true;
                return;
            }
            int node = open.poll();
            queued[node] = false;
            if (balance[node].signum() >= 0) continue;
            var able = new ArrayList<Integer>();
            double sum = 0;
            for (int p : makers.getOrDefault(node, List.of())) if (net(p, node).signum() > 0) {
                able.add(p);
                sum += shares.get(p).times * Model.about(net(p, node));
            }
            if (able.isEmpty()) {
                missing.put(node, balance[node].negate());
                continue;
            }
            var wanted = balance[node].negate();
            if (able.size() > 1 && sum > 0) for (int p : able) {
                long part = (long) (shares.get(p).times * Model.about(net(p, node)) / sum * (1 << 30));
                var count = wanted.multiply(part).shiftRight(30).divide(net(p, node));
                if (count.signum() > 0) execute(p, count);
            }
            wanted = balance[node].negate();
            if (wanted.signum() <= 0) continue;
            int best = able.get(0);
            double score = Double.NEGATIVE_INFINITY;
            for (int p : able) {
                double each = score(p, wanted.ceilDiv(net(p, node)));
                if (each > score) {
                    score = each;
                    best = p;
                }
            }
            execute(best, wanted.ceilDiv(net(best, node)));
        }
    }

    private double score(int p, PlannerAmount count) {
        var process = model.processes.get(p);
        switch (preference) {
            case SHARE: return shares.get(p).times;
            case STOCKED:
                double least = Double.MAX_VALUE;
                for (int s = 0; s < process.needs().length; s++) {
                    double most = 0;
                    for (int option : process.options()[s]) most = Math.max(most, Model.about(balance[option]));
                    least = Math.min(least, most / process.need(s));
                }
                return least;
            default:
                double sum = process.cost();
                for (int s = 0; s < process.needs().length; s++) {
                    double cheapest = Double.MAX_VALUE;
                    for (int option : process.options()[s]) cheapest = Math.min(cheapest, prices[option]);
                    sum += cheapest * process.need(s);
                }
                return -sum * Model.about(count);
        }
    }

    /** What one execution adds to a node. Inputs which could also use something else do not count against it. */
    private PlannerAmount net(int p, int node) { return net(model.processes.get(p), node); }

    static PlannerAmount net(Model.Process process, int node) {
        var sum = PlannerAmount.ZERO;
        for (int o = 0; o < process.outputs().length; o++) if (process.outputs()[o] == node) sum = sum.add(process.yields()[o]);
        for (int s = 0; s < process.needs().length; s++) {
            if (process.options()[s].length == 1 && process.options()[s][0] == node) sum = sum.subtract(process.needs()[s]);
        }
        return sum;
    }

    private void execute(int p, PlannerAmount count) { execute(p, count, null); }

    private void execute(int p, PlannerAmount count, PlannerAmount[][] taken) {
        var process = model.processes.get(p);
        times.merge(p, count, PlannerAmount::add);
        for (int o = 0; o < process.outputs().length; o++) add(process.outputs()[o], count.multiply(process.yields()[o]));
        for (int s = 0; s < process.needs().length; s++) {
            var left = count.multiply(process.needs()[s]);
            int[] options = process.options()[s];
            double[] parts = shares.get(p).parts[s];
            if (options.length == 1) {
                use(p, s, 0, left);
                continue;
            }
            var total = left;
            for (int k = 0; k < options.length; k++) if (parts[k] > 0) {
                var part = (taken != null ? taken[s][k] : total.multiply((long) (parts[k] * (1 << 30))).shiftRight(30)).min(left);
                left = left.subtract(part);
                use(p, s, k, part);
            }
            // The rest comes from wherever something is left over.
            while (left.signum() > 0) {
                int rest = -1;
                for (int k = 0; k < options.length; k++) {
                    if (parts[k] == 0 && balance[options[k]].signum() <= 0) continue;
                    if (rest < 0 || balance[options[k]].compareTo(balance[options[rest]]) > 0) rest = k;
                }
                var spare = balance[options[rest]];
                var part = spare.signum() > 0 ? left.min(spare) : left;
                left = left.subtract(part);
                use(p, s, rest, part);
            }
        }
    }

    private void use(int p, int s, int k, PlannerAmount amount) {
        if (amount.signum() == 0) return;
        uses.get(p)[s][k] = uses.get(p)[s][k].add(amount);
        add(model.processes.get(p).options()[s][k], amount.negate());
    }

    private void add(int node, PlannerAmount amount) {
        balance[node] = balance[node].add(amount);
        check(node);
    }

    private void reduce(int p) {
        var process = model.processes.get(p);
        var count = times.get(p);
        for (int output : process.outputs()) {
            var net = net(p, output);
            if (net.signum() > 0) count = count.min(balance[output].divide(net));
        }
        if (count.signum() <= 0) return;
        times.put(p, times.get(p).subtract(count));
        for (int o = 0; o < process.outputs().length; o++) {
            balance[process.outputs()[o]] = balance[process.outputs()[o]].subtract(count.multiply(process.yields()[o]));
        }
        for (int s = 0; s < process.needs().length; s++) {
            var back = count.multiply(process.needs()[s]);
            for (int k = 0; k < process.options()[s].length; k++) {
                var part = back.min(uses.get(p)[s][k]);
                back = back.subtract(part);
                uses.get(p)[s][k] = uses.get(p)[s][k].subtract(part);
                balance[process.options()[s][k]] = balance[process.options()[s][k]].add(part);
            }
        }
    }
}
