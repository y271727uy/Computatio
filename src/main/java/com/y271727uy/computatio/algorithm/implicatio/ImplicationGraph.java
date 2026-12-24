package com.y271727uy.computatio.algorithm.implicatio;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * An append-only directed hypergraph. An edge needs one option out of every input and then yields all of its outputs.
 *
 * <p>Nodes are told apart by {@code equals}. Edge values are never compared or hashed, so equal values may label
 * different edges. Every query is iterative and linear in the size of the graph.</p>
 */
public final class ImplicationGraph<N, E> {
    // Null while the nodes are numbers that stand for themselves.
    private Map<N, Integer> ids;
    List<N> nodes;
    List<E> values;
    private List<int[][]> inputs;
    private List<int[]> outputs;
    // Rebuilt after an edge or node has been added. Racing readers may build it twice, with equal results.
    private volatile Incidence incidence;

    /**
     * Inputs are numbered across all edges: those of edge e are firstInput[e] to firstInput[e + 1]. The inputs which
     * accept node n are users[offsets[n]] to users[offsets[n + 1]]; the edges which yield it are found in makers alike.
     */
    record Incidence(int[] firstInput, int[] owner, int[] offsets, int[] users, int[] makerOffsets, int[] makers) {}

    public ImplicationGraph() {
        ids = new HashMap<>();
        nodes = new ArrayList<>();
        values = new ArrayList<>();
        inputs = new ArrayList<>();
        outputs = new ArrayList<>();
    }

    private ImplicationGraph(ImplicationGraph<N, E> source) {
        ids = source.ids == null ? null : new HashMap<>(source.ids);
        nodes = new ArrayList<>(source.nodes);
        values = new ArrayList<>(source.values);
        inputs = new ArrayList<>(source.inputs);
        outputs = new ArrayList<>(source.outputs);
        incidence = source.incidence;
    }

    /**
     * A graph on the nodes 0 to {@code nodeCount - 1} whose edges are given by index. Neither the options of an input
     * nor the outputs of an edge may repeat a node. Takes ownership of the lists and arrays.
     */
    public static <E> ImplicationGraph<Integer, E> indexed(int nodeCount, List<E> values, List<int[][]> inputs, List<int[]> outputs) {
        var graph = new ImplicationGraph<Integer, E>();
        for (int n = 0; n < nodeCount; n++) graph.nodes.add(n);
        graph.ids = null;
        graph.values = values;
        graph.inputs = inputs;
        graph.outputs = outputs;
        return graph;
    }

    /** Nodes, edges and what is upstream of a set of targets. */
    public record Closure<N, E>(Set<N> nodes, List<E> edges) {}

    public ImplicationGraph<N, E> copy() { return new ImplicationGraph<>(this); }

    public int nodeCount() { return nodes.size(); }

    public int edgeCount() { return values.size(); }

    /** Adds an edge and returns its index. An input without options can never be satisfied. */
    public int add(E value, Collection<? extends Collection<? extends N>> edgeInputs, Collection<? extends N> edgeOutputs) {
        // Read everything first, so that a bad argument leaves the graph as it was.
        Object[][] groups = new Object[edgeInputs.size()][];
        int count = 0;
        for (Collection<? extends N> options : edgeInputs) groups[count++] = read(options, "input option");
        Object[] yielded = read(edgeOutputs, "output");
        if (ids == null) own();
        int[][] in = new int[groups.length][];
        for (int i = 0; i < in.length; i++) in[i] = index(groups[i]);
        inputs.add(in);
        outputs.add(index(yielded));
        values.add(value);
        incidence = null;
        return values.size() - 1;
    }

    int[][] inputs(int edge) { return inputs.get(edge); }

    int[] outputs(int edge) { return outputs.get(edge); }

    /** Builds the index that queries need, which otherwise happens with the first one. */
    public void prepare() { incidence(); }

    Incidence incidence() {
        Incidence known = incidence;
        if (known != null) return known;
        int edges = values.size();
        int[] firstInput = new int[edges + 1];
        for (int e = 0; e < edges; e++) firstInput[e + 1] = firstInput[e] + inputs.get(e).length;
        int[] owner = new int[firstInput[edges]];
        int[] offsets = new int[nodes.size() + 1];
        for (int e = 0; e < edges; e++) {
            Arrays.fill(owner, firstInput[e], firstInput[e + 1], e);
            for (int[] options : inputs.get(e)) for (int option : options) offsets[option + 1]++;
        }
        for (int n = 0; n < nodes.size(); n++) offsets[n + 1] += offsets[n];
        int[] users = new int[offsets[nodes.size()]];
        int[] fill = offsets.clone();
        for (int e = 0; e < edges; e++) {
            int[][] in = inputs.get(e);
            for (int i = 0; i < in.length; i++) for (int option : in[i]) users[fill[option]++] = firstInput[e] + i;
        }
        int[] makerOffsets = new int[nodes.size() + 1];
        for (int[] yielded : outputs) for (int output : yielded) makerOffsets[output + 1]++;
        for (int n = 0; n < nodes.size(); n++) makerOffsets[n + 1] += makerOffsets[n];
        int[] makers = new int[makerOffsets[nodes.size()]];
        fill = makerOffsets.clone();
        for (int e = 0; e < edges; e++) for (int output : outputs.get(e)) makers[fill[output]++] = e;
        return incidence = new Incidence(firstInput, owner, offsets, users, makerOffsets, makers);
    }

    /** The index of a node, or null if it does not occur. */
    Integer find(Object node) {
        if (ids != null) return ids.get(node);
        return node instanceof Integer n && n >= 0 && n < nodes.size() ? n : null;
    }

    int id(N node) {
        Integer known = find(node);
        if (known != null) return known;
        int id = nodes.size();
        ids.put(node, id);
        nodes.add(node);
        incidence = null;
        return id;
    }

    /** Makes a graph that was given by index ready for changes. */
    private void own() {
        ids = new HashMap<>();
        for (int n = 0; n < nodes.size(); n++) ids.put(nodes.get(n), n);
        values = new ArrayList<>(values);
        inputs = new ArrayList<>(inputs);
        outputs = new ArrayList<>(outputs);
    }

    private static Object[] read(Collection<?> source, String name) {
        Object[] result = source.toArray();
        for (Object node : result) Objects.requireNonNull(node, name);
        return result;
    }

    /** Indices without repeats, in order of first occurrence. */
    @SuppressWarnings("unchecked")
    private int[] index(Object[] source) {
        if (source.length > 16) source = new LinkedHashSet<>(Arrays.asList(source)).toArray();
        int[] result = new int[source.length];
        int size = 0;
        for (Object node : source) {
            int id = id((N) node), i = 0;
            while (i < size && result[i] != id) i++;
            if (i == size) result[size++] = id;
        }
        return size == result.length ? result : Arrays.copyOf(result, size);
    }

    private static <N> Set<N> distinct(Collection<? extends N> source, String name) {
        Set<N> result = new LinkedHashSet<>();
        for (N node : source) result.add(Objects.requireNonNull(node, name));
        return result;
    }

    /**
     * Everything obtainable from {@code starts}, by counting down the unsatisfied inputs of each edge (Dowling and
     * Gallier 1984). Nothing is used up. Each edge fires at most once, as soon as its last input is satisfied.
     */
    public ForwardReach<N, E> reach(Collection<? extends N> starts) {
        int edges = values.size();
        Incidence incidence = incidence();
        int[] firstInput = incidence.firstInput(), owner = incidence.owner();
        int[] offsets = incidence.offsets(), users = incidence.users();

        int[] producer = new int[nodes.size()];
        Arrays.fill(producer, ForwardReach.UNREACHED);
        int[] choice = new int[owner.length];
        Arrays.fill(choice, -1);
        int[] waiting = new int[edges];
        int[] fired = new int[edges];
        int firedCount = 0;
        int[] queue = new int[nodes.size()];
        int tail = 0;
        Set<N> reached = new LinkedHashSet<>();
        for (N start : starts) {
            // A start which no edge mentions is still something the caller has.
            if (!reached.add(Objects.requireNonNull(start, "start"))) continue;
            Integer id = find(start);
            if (id == null) continue;
            producer[id] = ForwardReach.START;
            queue[tail++] = id;
        }
        for (int e = 0; e < edges; e++) {
            waiting[e] = inputs.get(e).length;
            if (waiting[e] > 0) continue;
            fired[firedCount++] = e;
            tail = release(e, producer, queue, tail, reached);
        }
        for (int head = 0; head < tail; head++) {
            int node = queue[head];
            for (int k = offsets[node]; k < offsets[node + 1]; k++) {
                int input = users[k];
                if (choice[input] >= 0) continue;
                choice[input] = node;
                int e = owner[input];
                if (--waiting[e] > 0) continue;
                fired[firedCount++] = e;
                tail = release(e, producer, queue, tail, reached);
            }
        }
        return new ForwardReach<>(this, reached, producer, firstInput, choice, firedCount == edges ? fired : Arrays.copyOf(fired, firedCount));
    }

    private int release(int edge, int[] producer, int[] queue, int tail, Set<N> reached) {
        for (int output : outputs.get(edge)) {
            if (producer[output] != ForwardReach.UNREACHED) continue;
            producer[output] = edge;
            reached.add(nodes.get(output));
            queue[tail++] = output;
        }
        return tail;
    }

    /** Every edge which may contribute to {@code targets} through any option, and the nodes involved. */
    public Closure<N, E> closure(Collection<? extends N> targets) {
        Set<N> seen = distinct(targets, "target");
        Region region = region(targets, true);
        for (int node : region.nodes()) seen.add(nodes.get(node));
        List<E> edges = new ArrayList<>(region.edges().length);
        for (int e : region.edges()) edges.add(values.get(e));
        return new Closure<>(Collections.unmodifiableSet(seen), Collections.unmodifiableList(edges));
    }

    /** The closure as indices, breadth first, with the same nodes and edges as flags. Edges are only listed on request. */
    record Region(int[] nodes, int[] edges, boolean[] hasNode, boolean[] hasEdge) {}

    Region region(Collection<? extends N> targets, boolean listed) {
        Incidence incidence = incidence();
        int[] offsets = incidence.makerOffsets(), makers = incidence.makers();
        boolean[] hasNode = new boolean[offsets.length - 1], hasEdge = new boolean[incidence.firstInput().length - 1];
        int[] queue = new int[hasNode.length], taken = new int[listed ? hasEdge.length : 0];
        int tail = 0, count = 0;
        for (N target : targets) {
            Integer id = find(Objects.requireNonNull(target, "target"));
            if (id == null || hasNode[id]) continue;
            hasNode[id] = true;
            queue[tail++] = id;
        }
        for (int head = 0; head < tail; head++) {
            for (int k = offsets[queue[head]]; k < offsets[queue[head] + 1]; k++) {
                int e = makers[k];
                if (hasEdge[e]) continue;
                hasEdge[e] = true;
                if (listed) taken[count++] = e;
                for (int[] options : inputs.get(e)) for (int option : options) {
                    if (hasNode[option]) continue;
                    hasNode[option] = true;
                    queue[tail++] = option;
                }
            }
        }
        return new Region(Arrays.copyOf(queue, tail), count == taken.length ? taken : Arrays.copyOf(taken, count), hasNode, hasEdge);
    }
}
