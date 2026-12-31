package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;
import com.y271727uy.computatio.algorithm.implicatio.ImplicationGraph;
import com.y271727uy.computatio.algorithm.implicatio.LinearRates;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.Set;

/** Nodes and processes as indices, with exact amounts. Not changed once a solver works on it. */
public final class Model<N, P> {
    /** Each input takes its amount from any mixture of its options; {@code cost} is due per execution. */
    static final class Process {
        private final PlannerAmount[] needs, yields;
        private final int[][] options;
        private final int[] outputs;
        private final long cost;
        private final int priority;

        Process(PlannerAmount[] needs, int[][] options, int[] outputs, PlannerAmount[] yields, long cost) {
            this(needs, options, outputs, yields, cost, 0);
        }

        Process(PlannerAmount[] needs, int[][] options, int[] outputs, PlannerAmount[] yields, long cost, int priority) {
            this.needs = needs;
            this.options = options;
            this.outputs = outputs;
            this.yields = yields;
            this.cost = cost;
            this.priority = priority;
        }

        double need(int s) { return Model.about(needs[s]); }

        double yielded(int o) { return Model.about(yields[o]); }

        /** The part of a need that does not come back. */
        double spent(int s) {
            double spent = need(s);
            if (options[s].length == 1) for (int o = 0; o < outputs.length; o++) {
                if (outputs[o] == options[s][0]) spent = Math.max(0, spent - yielded(o));
            }
            return spent;
        }

        PlannerAmount[] needs() { return needs; }

        int[][] options() { return options; }

        int[] outputs() { return outputs; }

        PlannerAmount[] yields() { return yields; }

        long cost() { return cost; }

        int priority() { return priority; }
    }

    final List<N> nodes;
    final List<P> values;
    final List<Process> processes;
    final Map<N, Integer> ids;
    PlannerAmount[] stock = {};
    PlannerAmount[] demand = {};
    // All processes as a graph, once prepared. Shared by models that differ only in their amounts.
    private Indexed whole;
    // For each node an array with nothing else, which the many processes that mention only that node have in common.
    private int[][] alone = {};
    private int minPriority = Integer.MAX_VALUE;
    private int maxPriority = Integer.MIN_VALUE;

    /** Some processes as a graph, with what each of them costs. */
    record Indexed(ImplicationGraph<Integer, Integer> graph, LinearRates rates) {}

    public Model() {
        this(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new HashMap<>());
    }

    private Model(List<N> nodes, List<P> values, List<Process> processes, Map<N, Integer> ids) {
        this.nodes = nodes;
        this.values = values;
        this.processes = processes;
        this.ids = ids;
    }

    public Model<N, P> copy() {
        var copy = new Model<>(new ArrayList<>(nodes), new ArrayList<>(values), new ArrayList<>(processes), new HashMap<>(ids));
        copy.stock = stock.clone();
        copy.demand = demand.clone();
        copy.minPriority = minPriority;
        copy.maxPriority = maxPriority;
        return copy;
    }

    boolean hasDifferentPriorities() { return !processes.isEmpty() && minPriority < maxPriority; }

    public boolean knows(N node) { return ids.containsKey(node); }

    /** The same processes with amounts that can be changed separately, for nodes that are known already. */
    public Model<N, P> withOwnAmounts() { return with(stock.clone(), demand.clone()); }

    /** Does what every solver would have to do first, unless that has happened. No processes may be added afterwards. */
    public Model<N, P> prepare() {
        if (whole != null) return this;
        whole = kept(Set.of());
        whole.graph().prepare();
        return this;
    }

    private int id(N node) {
        Integer known = ids.get(Objects.requireNonNull(node, "node"));
        if (known != null) return known;
        int id = nodes.size();
        ids.put(node, id);
        nodes.add(node);
        if (id == stock.length) {
            stock = Arrays.copyOf(stock, Math.max(16, 2 * id));
            demand = Arrays.copyOf(demand, stock.length);
            Arrays.fill(stock, id, stock.length, PlannerAmount.ZERO);
            Arrays.fill(demand, id, stock.length, PlannerAmount.ZERO);
        }
        return id;
    }

    public void stock(N node, PlannerAmount amount) {
        // Numbering a new node may replace the arrays.
        int id = id(node);
        stock[id] = amount;
    }

    public void demand(N node, PlannerAmount amount) {
        int id = id(node);
        demand[id] = amount;
    }

    /** Each input has an amount and the nodes it may be taken from. The outputs must be distinct. */
    public void process(P value, long cost, List<PlannerAmount> needs, List<Collection<? extends N>> inputs, List<N> outputs, List<PlannerAmount> yields) {
        process(value, cost, 0, needs, inputs, outputs, yields);
    }

    /** Each input has an amount and the nodes it may be taken from. The outputs must be distinct. */
    public void process(P value, long cost, int priority, List<PlannerAmount> needs, List<Collection<? extends N>> inputs, List<N> outputs, List<PlannerAmount> yields) {
        var options = new int[needs.size()][];
        for (int s = 0; s < options.length; s++) options[s] = ids(inputs.get(s));
        int[] yielded = ids(outputs);
        values.add(value);
        processes.add(new Process(needs.toArray(new PlannerAmount[options.length]), options, yielded, yields.toArray(new PlannerAmount[yielded.length]), cost, priority));
        if (priority < minPriority) minPriority = priority;
        if (priority > maxPriority) maxPriority = priority;
    }

    private int[] alone(N node) {
        int id = id(node);
        if (id >= alone.length) alone = Arrays.copyOf(alone, stock.length);
        return alone[id] == null ? alone[id] = new int[]{id} : alone[id];
    }

    /** Indices without repeats, in order of first occurrence. */
    private int[] ids(Collection<? extends N> options) {
        if (options.size() == 1) return alone(options instanceof List<? extends N> list ? list.get(0) : options.iterator().next());
        if (options.size() > 16) return options.stream().mapToInt(this::id).distinct().toArray();
        int[] result = new int[options.size()];
        int size = 0;
        for (N node : options) {
            int id = id(node), i = 0;
            while (i < size && result[i] != id) i++;
            if (i == size) result[size++] = id;
        }
        return size == result.length ? result : Arrays.copyOf(result, size);
    }

    /** Adds a process that yields one of a node from nothing. */
    void source(int node, long cost) {
        values.add(null);
        processes.add(new Process(new PlannerAmount[0], new int[0][], new int[]{node}, new PlannerAmount[]{PlannerAmount.ONE}, cost, 0));
        if (0 < minPriority) minPriority = 0;
        if (0 > maxPriority) maxPriority = 0;
    }

    /** The same nodes and processes at other costs; sources may be added without changing this model. */
    Model<N, P> free() {
        var result = new Model<>(nodes, new ArrayList<>(values), new ArrayList<>(processes.size()), ids);
        for (var p : processes) result.processes.add(new Process(p.needs, p.options, p.outputs, p.yields, 0, 0));
        if (!result.processes.isEmpty()) result.minPriority = result.maxPriority = 0;
        result.stock = stock.clone();
        result.demand = demand.clone();
        return result;
    }

    /** The same nodes, stock, demand, and process priorities with replacement costs per process. */
    Model<N, P> withCosts(long[] costs) {
        var result = new Model<>(nodes, values, new ArrayList<>(processes.size()), ids);
        for (int p = 0; p < processes.size(); p++) {
            var each = processes.get(p);
            result.processes.add(new Process(each.needs, each.options, each.outputs, each.yields, costs[p], each.priority));
        }
        result.stock = stock;
        result.demand = demand;
        result.minPriority = minPriority;
        result.maxPriority = maxPriority;
        return result;
    }

    /** The same processes with another stock and demand. */
    Model<N, P> with(PlannerAmount[] stock, PlannerAmount[] demand) {
        var result = new Model<>(nodes, values, processes, ids);
        result.stock = stock;
        result.demand = demand;
        result.whole = whole;
        result.minPriority = minPriority;
        result.maxPriority = maxPriority;
        return result;
    }

    ImplicationGraph<Integer, Integer> graph() { return kept(Set.of()).graph(); }

    /** 0, 1, 2 and so on, without storing them. */
    private static final class FirstNumbers extends AbstractList<Integer> implements RandomAccess {
        private final int size;

        FirstNumbers(int size) { this.size = size; }

        @Override
        public Integer get(int index) { return Objects.checkIndex(index, size); }

        @Override
        public int size() { return size; }
    }

    Indexed kept(Set<Integer> without) {
        if (without.isEmpty() && whole != null) return whole;
        if (without.isEmpty()) return kept(new FirstNumbers(processes.size()));
        var kept = new ArrayList<Integer>(processes.size());
        for (int p = 0; p < processes.size(); p++) if (!without.contains(p)) kept.add(p);
        return kept(kept);
    }

    Indexed kept(List<Integer> kept) { return new Indexed(graph(kept), rates(kept)); }

    private ImplicationGraph<Integer, Integer> graph(List<Integer> kept) {
        var inputs = new ArrayList<int[][]>(kept.size());
        var outputs = new ArrayList<int[]>(kept.size());
        for (int p : kept) {
            inputs.add(processes.get(p).options);
            outputs.add(processes.get(p).outputs);
        }
        return ImplicationGraph.indexed(nodes.size(), kept, inputs, outputs);
    }

    /** What is used up per execution, plus something small that keeps detours through free processes unattractive. */
    private LinearRates rates(List<Integer> kept) {
        int count = kept.size();
        double[] base = new double[count];
        int[] firstOutput = new int[count + 1];
        int inputs = 0;
        for (int e = 0; e < count; e++) {
            var process = processes.get(kept.get(e));
            base[e] = process.cost + 1e-6;
            inputs += process.needs.length;
            firstOutput[e + 1] = firstOutput[e] + process.yields.length;
        }
        double[] rates = new double[inputs], yields = new double[firstOutput[count]];
        int input = 0, output = 0;
        for (int p : kept) {
            var process = processes.get(p);
            for (int s = 0; s < process.needs.length; s++) {
                double spent = process.spent(s);
                rates[input++] = spent > 0 ? spent : -process.need(s);
            }
            for (int o = 0; o < process.yields.length; o++) yields[output++] = process.yielded(o);
        }
        return new LinearRates(base, rates, firstOutput, yields);
    }

    /**
     * An amount as a double, for proposals. Never infinite, as calculating with that leads to numbers that are none.
     * Proposals for amounts beyond that are poor, but get checked like all others.
     */
    static double about(PlannerAmount amount) { return finite(amount.doubleValue()); }

    private static double finite(double value) { return Math.max(-Double.MAX_VALUE, Math.min(Double.MAX_VALUE, value)); }

    /** A double without its fraction, as an exact number. */
    static BigInteger whole(double value) { return new BigDecimal(finite(value)).toBigInteger(); }

    static List<Integer> boxed(int[] values) { return Arrays.stream(values).boxed().toList(); }

    Map<N, PlannerAmount> named(PlannerAmount[] amounts) {
        var result = new LinkedHashMap<N, PlannerAmount>();
        for (int n = 0; n < nodes.size(); n++) if (amounts[n].signum() != 0) result.put(nodes.get(n), amounts[n]);
        return result;
    }
}
