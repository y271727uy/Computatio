package com.y271727uy.computatio.algorithm.implicatio;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * Cheapest derivations, settled in price order as in Knuth's generalisation of Dijkstra's algorithm (1977).
 *
 * <p>Knuth requires that an edge never costs less than one of its inputs. Here it may, for instance because it yields
 * many at once: a node is then opened again when its price drops. A cheaper offer which would make a node depend on
 * itself is turned down, so the chosen edges can always be put in an executable order.</p>
 *
 * <p>Starts can be taken away later, which only works out again what depended on them.</p>
 */
public final class RoutePricing<N, E> {
    private static final int NONE = -2;
    private static final int START = -1;
    // Bounds the work of repeated price drops, which could otherwise be exponential. Later drops still reach every
    // price in finish(), but no longer change routes. More openings hardly improved routes in large random graphs.
    private static final int MAX_OPENINGS = 4;

    @FunctionalInterface
    public interface Price<N, E> {
        double of(E edge, double[] inputs, N output);
    }

    public record Step<N, E>(E edge, List<N> inputs) {}

    private final ImplicationGraph<N, E> graph;
    // Null when everything is priced.
    private final Set<N> targets;
    private final ImplicationGraph.Region region;
    private final Map<N, Double> starts;
    // One of these two is null.
    private final Price<? super N, ? super E> price;
    private final LinearRates linear;
    private final int[] firstInput, owner, offsets, users, makerOffsets, makers;
    private final int nodes, edges;
    private final double[] prices;
    private final int[] producer, choice, waiting;
    // How many nodes an edge currently produces.
    private final int[] uses;
    private final int[] openings;
    // Binary heap of nodes by price, then by index.
    private final int[] heap, position;
    private int size;
    // Marks for the search in dependsOn.
    private final int[] seen, stack;
    private int stamp;
    // Position of the producer of each node in an executable order.
    private final int[] order;
    private final BitSet visited = new BitSet();
    // Nodes whose price or producer is not the one that finish() has seen last.
    private final boolean[] changed;

    private RoutePricing(ImplicationGraph<N, E> graph, Collection<? extends N> targets, Map<? extends N, Double> starts,
            Price<? super N, ? super E> price, LinearRates linear) {
        this.graph = graph;
        this.targets = targets == null ? null : Set.copyOf(targets);
        region = targets == null ? null : graph.region(targets, false);
        this.starts = new HashMap<>(starts);
        this.price = price;
        this.linear = linear;
        var incidence = graph.incidence();
        firstInput = incidence.firstInput();
        owner = incidence.owner();
        offsets = incidence.offsets();
        users = incidence.users();
        makerOffsets = incidence.makerOffsets();
        makers = incidence.makers();
        nodes = offsets.length - 1;
        edges = firstInput.length - 1;
        prices = new double[nodes];
        Arrays.fill(prices, Double.POSITIVE_INFINITY);
        producer = new int[nodes];
        Arrays.fill(producer, NONE);
        choice = new int[owner.length];
        Arrays.fill(choice, -1);
        waiting = new int[edges];
        uses = new int[edges];
        openings = new int[nodes];
        heap = new int[nodes];
        position = new int[nodes];
        Arrays.fill(position, -1);
        seen = new int[nodes];
        stack = new int[nodes];
        changed = new boolean[nodes];
        order = new int[nodes];
    }

    /** Prices everything, or only what {@code targets} may depend on unless that is null. */
    public static <N, E> RoutePricing<N, E> of(ImplicationGraph<N, E> graph, Collection<? extends N> targets,
            Map<? extends N, Double> starts, Price<? super N, ? super E> price) {
        return new RoutePricing<N, E>(graph, targets, Map.copyOf(starts), price, null).complete();
    }

    /** The same with linear prices, which is faster. */
    public static <N, E> RoutePricing<N, E> of(ImplicationGraph<N, E> graph, Collection<? extends N> targets,
            Map<? extends N, Double> starts, LinearRates rates) {
        return new RoutePricing<N, E>(graph, targets, starts, null, rates).complete();
    }

    private RoutePricing<N, E> complete() {
        run();
        finish();
        return this;
    }

    private void run() {
        starts.forEach((node, value) -> {
            check(value);
            Integer id = graph.find(node);
            if (id != null && (region == null || region.hasNode()[id]) && value < Double.POSITIVE_INFINITY) offer(id, START, value);
        });
        for (int e = 0; e < edges; e++) {
            waiting[e] = firstInput[e + 1] - firstInput[e];
            if (waiting[e] == 0 && (region == null || region.hasEdge()[e])) evaluate(e);
        }
        settle();
    }

    /**
     * Takes starts away. Where every edge costs at least as much as its inputs, prices are the same as without these
     * starts from the beginning. Otherwise they may differ slightly, as the order of events decides about loops.
     */
    public void withoutStarts(Collection<? extends N> gone) {
        int[] affected = new int[nodes];
        boolean[] lost = new boolean[nodes];
        int count = 0;
        for (N start : gone) {
            if (starts.remove(start) == null) continue;
            Integer id = graph.find(start);
            if (id == null || id >= nodes || producer[id] != START || lost[id]) continue;
            lost[id] = true;
            affected[count++] = id;
        }
        if (count == 0) return;
        // Everything that was made from them in the chosen way.
        for (int head = 0; head < count; head++) {
            int node = affected[head];
            for (int k = offsets[node]; k < offsets[node + 1]; k++) {
                int e = owner[users[k]];
                if (choice[users[k]] != node || uses[e] == 0) continue;
                for (int output : graph.outputs(e)) if (producer[output] == e && !lost[output]) {
                    lost[output] = true;
                    affected[count++] = output;
                }
            }
        }
        for (int a = 0; a < count; a++) {
            int node = affected[a];
            if (producer[node] >= 0) uses[producer[node]]--;
            producer[node] = NONE;
            prices[node] = Double.POSITIVE_INFINITY;
            openings[node] = 0;
            changed[node] = true;
        }
        // Inputs fall back on the cheapest option that is left.
        for (int a = 0; a < count; a++) {
            for (int k = offsets[affected[a]]; k < offsets[affected[a] + 1]; k++) {
                int input = users[k], e = owner[input];
                if (choice[input] < 0 || !lost[choice[input]]) continue;
                int best = -1;
                for (int option : graph.inputs(e)[input - firstInput[e]]) {
                    if (openings[option] > 0 && (best < 0 || before(option, best))) best = option;
                }
                choice[input] = best;
                if (best < 0) waiting[e]++;
            }
        }
        for (int n = 0; n < nodes; n++) if (openings[n] > 1) openings[n] = 1;
        // Nothing depends on the lost nodes now, so any edge that can still be used may yield them.
        for (int a = 0; a < count; a++) {
            int node = affected[a];
            // It may be a start itself which had been undercut.
            Double own = starts.get(graph.nodes.get(node));
            if (own != null && own < prices[node]) offer(node, START, own);
            for (int k = makerOffsets[node]; k < makerOffsets[node + 1]; k++) {
                int e = makers[k];
                if (waiting[e] > 0 || region != null && !region.hasEdge()[e]) continue;
                double offered = quote(e, node);
                if (offered < prices[node]) offer(node, e, offered);
            }
        }
        settle();
        finish();
    }

    private void settle() {
        while (size > 0) {
            int node = poll();
            openings[node]++;
            for (int k = offsets[node]; k < offsets[node + 1]; k++) {
                int input = users[k];
                int e = owner[input];
                if (region != null && !region.hasEdge()[e]) continue;
                int old = choice[input];
                if (old < 0) {
                    choice[input] = node;
                    waiting[e]--;
                } else if (old != node) {
                    if (!(prices[node] < prices[old]) || reliedOn(e) && dependsOn(node, -1, e)) continue;
                    choice[input] = node;
                }
                if (waiting[e] == 0) evaluate(e);
            }
        }
    }

    private void evaluate(int edge) {
        for (int output : graph.outputs(edge)) {
            if (region != null && !region.hasNode()[output]) continue;
            double offered = quote(edge, output);
            // Nodes become inputs only once opened, so nothing can depend on one that never was.
            if (offered < prices[output] && (openings[output] == 0 || producer[output] == edge || !needs(edge, output))) {
                offer(output, edge, offered);
            }
        }
    }

    private double quote(int edge, int output) {
        if (linear != null) return linearQuote(edge, output);
        double[] inputs = new double[firstInput[edge + 1] - firstInput[edge]];
        for (int i = 0; i < inputs.length; i++) inputs[i] = prices[choice[firstInput[edge] + i]];
        double value = price.of(graph.values.get(edge), inputs, graph.nodes.get(output));
        check(value);
        return value;
    }

    private double linearQuote(int edge, int output) {
        int[] outputs = graph.outputs(edge);
        int o = 0;
        while (outputs[o] != output) o++;
        double yield = linear.yields()[linear.firstOutput()[edge] + o];
        double sum = linear.base()[edge];
        double[] rates = linear.rates();
        for (int i = firstInput[edge]; i < firstInput[edge + 1]; i++) {
            double rate = rates[i];
            if (choice[i] == output) {
                if (rate < 0) rate = -rate;
                else if (graph.inputs(edge)[i - firstInput[edge]].length == 1) rate += yield;
            }
            if (rate > 0) sum += prices[choice[i]] * rate;
        }
        double value = sum / yield;
        check(value);
        return value;
    }

    private static void check(double value) {
        if (!(value >= 0)) throw new IllegalArgumentException("Prices must be numbers of at least 0, not " + value);
    }

    private void offer(int node, int edge, double value) {
        if (producer[node] >= 0) uses[producer[node]]--;
        if (edge >= 0) uses[edge]++;
        producer[node] = edge;
        prices[node] = value;
        changed[node] = true;
        if (openings[node] < MAX_OPENINGS) push(node);
    }

    /** False only if no chosen input is an output of {@code edge}. */
    private boolean reliedOn(int edge) {
        if (uses[edge] == 0) return false;
        for (int output : graph.outputs(edge)) if (producer[output] == edge && openings[output] > 0) return true;
        return false;
    }

    private boolean needs(int edge, int node) {
        for (int i = firstInput[edge]; i < firstInput[edge + 1]; i++) if (dependsOn(choice[i], node, -1)) return true;
        return false;
    }

    /** Whether having {@code from} in the chosen way involves the node {@code target} or the edge {@code through}. */
    private boolean dependsOn(int from, int target, int through) {
        stamp++;
        int top = 0;
        stack[top++] = from;
        seen[from] = stamp;
        while (top > 0) {
            int node = stack[--top];
            if (node == target) return true;
            int e = producer[node];
            if (e < 0) continue;
            if (e == through) return true;
            for (int i = firstInput[e]; i < firstInput[e + 1]; i++) {
                if (seen[choice[i]] == stamp) continue;
                seen[choice[i]] = stamp;
                stack[top++] = choice[i];
            }
        }
        return false;
    }

    /** Orders the chosen edges and works out every price once more from the final choices. */
    private void finish() {
        visited.clear();
        // Every chosen edge produces some node, so there are no more of them than nodes. With the next input to look at.
        int[] path = new int[nodes], cursor = new int[nodes];
        int position = 0;
        for (int root = 0; root < edges; root++) {
            if (uses[root] == 0 || visited.get(root)) continue;
            int depth = 0;
            path[depth] = root;
            cursor[depth++] = firstInput[root];
            visited.set(root);
            while (depth > 0) {
                int e = path[depth - 1];
                if (cursor[depth - 1] < firstInput[e + 1]) {
                    int maker = producer[choice[cursor[depth - 1]++]];
                    if (maker < 0 || visited.get(maker)) continue;
                    visited.set(maker);
                    path[depth] = maker;
                    cursor[depth++] = firstInput[maker];
                    continue;
                }
                depth--;
                for (int output : graph.outputs(e)) if (producer[output] == e) order[output] = position;
                position++;
                boolean stale = false;
                for (int i = firstInput[e]; i < firstInput[e + 1] && !stale; i++) stale = changed[choice[i]];
                for (int output : graph.outputs(e)) if (producer[output] == e && (stale || changed[output])) {
                    double value = quote(e, output);
                    changed[output] |= value != prices[output];
                    prices[output] = value;
                }
            }
        }
        Arrays.fill(changed, false);
    }

    ImplicationGraph<N, E> graph() { return graph; }

    private Integer find(N node) {
        Integer id = graph.find(node);
        if (region != null && (id == null || id >= nodes ? !targets.contains(node) : !region.hasNode()[id])) {
            throw new IllegalArgumentException("Not among what the targets depend on: " + node);
        }
        return id;
    }

    public OptionalDouble price(N node) {
        Integer id = find(node);
        double value = id != null && id < nodes ? prices[id] : starts.containsKey(node) ? starts.get(node) : Double.POSITIVE_INFINITY;
        return value < Double.POSITIVE_INFINITY ? OptionalDouble.of(value) : OptionalDouble.empty();
    }

    /** The price, or 0 for anything that has none or was not asked for. */
    public double known(N node) {
        Integer id = graph.find(node);
        return id != null && id < nodes && prices[id] < Double.POSITIVE_INFINITY ? prices[id] : 0;
    }

    public Optional<List<Step<N, E>>> route(Collection<? extends N> targets) {
        var needed = new BitSet();
        // Nodes, one for each edge that is needed to produce them.
        List<Integer> chosen = new ArrayList<>();
        for (N target : targets) {
            if (price(Objects.requireNonNull(target, "target")).isEmpty()) return Optional.empty();
            Integer id = graph.find(target);
            if (id != null && id < nodes) need(id, needed, chosen);
        }
        for (int next = 0; next < chosen.size(); next++) {
            int e = producer[chosen.get(next)];
            for (int i = firstInput[e]; i < firstInput[e + 1]; i++) need(choice[i], needed, chosen);
        }
        chosen.sort((a, b) -> Integer.compare(order[a], order[b]));
        List<Step<N, E>> result = new ArrayList<>(chosen.size());
        for (int node : chosen) {
            int e = producer[node];
            List<N> inputs = new ArrayList<>(firstInput[e + 1] - firstInput[e]);
            for (int i = firstInput[e]; i < firstInput[e + 1]; i++) inputs.add(graph.nodes.get(choice[i]));
            result.add(new Step<>(graph.values.get(e), Collections.unmodifiableList(inputs)));
        }
        return Optional.of(Collections.unmodifiableList(result));
    }

    private void need(int node, BitSet needed, List<Integer> chosen) {
        int edge = producer[node];
        if (edge < 0 || needed.get(edge)) return;
        needed.set(edge);
        chosen.add(node);
    }

    private boolean before(int a, int b) { return prices[a] < prices[b] || prices[a] == prices[b] && a < b; }

    /** Adds a node, or moves it up after its price has dropped. */
    private void push(int node) {
        int i = position[node] < 0 ? size++ : position[node];
        for (; i > 0 && before(node, heap[(i - 1) >>> 1]); i = (i - 1) >>> 1) place(i, heap[(i - 1) >>> 1]);
        place(i, node);
    }

    private int poll() {
        int first = heap[0];
        position[first] = -1;
        int node = heap[--size];
        if (size == 0) return first;
        int i = 0;
        for (int child; (child = 2 * i + 1) < size; i = child) {
            if (child + 1 < size && before(heap[child + 1], heap[child])) child++;
            if (!before(heap[child], node)) break;
            place(i, heap[child]);
        }
        place(i, node);
        return first;
    }

    private void place(int index, int node) {
        heap[index] = node;
        position[node] = index;
    }
}
