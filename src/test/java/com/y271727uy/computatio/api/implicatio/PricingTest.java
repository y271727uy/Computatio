package com.y271727uy.computatio.api.implicatio;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PricingTest {
    private record Edge(double cost, int yield, List<Set<Integer>> inputs, Set<Integer> outputs) {}

    private static double price(Edge edge, double[] inputs, int output) {
        return (edge.cost() + Arrays.stream(inputs).sum()) / edge.yield();
    }

    private static List<Edge> randomEdges(Random random, int nodes, int maxYield) {
        var edges = new ArrayList<Edge>();
        for (int e = random.nextInt(16); e > 0; e--) {
            var inputs = new ArrayList<Set<Integer>>();
            for (int i = 1 + random.nextInt(3); i > 0; i--) inputs.add(pick(random, nodes));
            edges.add(new Edge(random.nextInt(5), 1 + random.nextInt(maxYield), inputs, pick(random, nodes)));
        }
        return edges;
    }

    private static Set<Integer> pick(Random random, int nodes) {
        var result = new LinkedHashSet<>(Set.of(random.nextInt(nodes)));
        if (random.nextInt(3) == 0) result.add(random.nextInt(nodes));
        return result;
    }

    private static Implicatio<Integer, Edge> graph(List<Edge> edges) {
        var builder = Implicatio.<Integer, Edge>builder();
        for (Edge edge : edges) builder.edge(edge, edge.inputs(), edge.outputs());
        return builder.build();
    }

    private static Map<Integer, Double> starts(Random random, int nodes) {
        var starts = new HashMap<Integer, Double>();
        for (int i = random.nextInt(4); i > 0; i--) starts.put(random.nextInt(nodes), (double) random.nextInt(9));
        return starts;
    }

    private static void checkRoute(Pricing<Integer, Edge> pricing, Map<Integer, Double> starts, int node) {
        var route = pricing.route(List.of(node)).orElseThrow();
        var paid = new HashMap<>(starts);
        assertEquals(route.size(), new HashSet<>(route).size());
        for (var step : route) {
            var edge = step.edge();
            double[] inputs = new double[edge.inputs().size()];
            for (int i = 0; i < inputs.length; i++) {
                int option = step.inputs().get(i);
                assertTrue(edge.inputs().get(i).contains(option));
                assertTrue(paid.containsKey(option), "input used before it is available");
                inputs[i] = paid.get(option);
            }
            for (int output : edge.outputs()) paid.merge(output, price(edge, inputs, output), Math::min);
        }
        // Replaying may turn up a cheaper by-product on the way, but never costs more than quoted.
        assertTrue(paid.get(node) <= pricing.price(node).orElseThrow() + 1e-9);
    }

    @Test
    void pricesAreOptimalWhenNoEdgeIsCheaperThanItsInputs() {
        var random = new Random(1977);
        for (int sample = 0; sample < 20_000; sample++) {
            int nodes = 1 + random.nextInt(10);
            var edges = randomEdges(random, nodes, 1);
            var starts = starts(random, nodes);
            double[] best = new double[nodes];
            Arrays.fill(best, Double.POSITIVE_INFINITY);
            starts.forEach((node, value) -> best[node] = value);
            for (boolean changed = true; changed; ) {
                changed = false;
                for (Edge edge : edges) {
                    double[] inputs = edge.inputs().stream()
                        .mapToDouble(options -> options.stream().mapToDouble(o -> best[o]).min().orElseThrow()).toArray();
                    for (int output : edge.outputs()) if (price(edge, inputs, output) < best[output]) {
                        best[output] = price(edge, inputs, output);
                        changed = true;
                    }
                }
            }
            var pricing = graph(edges).prices(starts, PricingTest::price);
            for (int node = 0; node < nodes; node++) {
                assertEquals(best[node], pricing.price(node).orElse(Double.POSITIVE_INFINITY));
                if (best[node] < Double.POSITIVE_INFINITY) checkRoute(pricing, starts, node);
                else assertTrue(pricing.route(List.of(node)).isEmpty());
            }
            int target = random.nextInt(nodes);
            var closure = graph(edges).closure(List.of(target));
            var limited = graph(edges).prices(List.of(target), starts, PricingTest::price);
            for (int node = 0; node < nodes; node++) {
                int asked = node;
                if (closure.nodes().contains(node)) assertEquals(pricing.price(node), limited.price(node));
                else assertThrows(IllegalArgumentException.class, () -> limited.price(asked));
            }
        }
    }

    @Test
    void routesStayExecutableWhenEdgesMultiply() {
        var random = new Random(3);
        for (int sample = 0; sample < 40_000; sample++) {
            int nodes = 1 + random.nextInt(10);
            var graph = graph(randomEdges(random, nodes, 6));
            var starts = starts(random, nodes);
            var reach = graph.reach(starts.keySet());
            var pricing = graph.prices(starts, PricingTest::price);
            for (int node = 0; node < nodes; node++) {
                assertEquals(reach.contains(node), pricing.price(node).isPresent());
                if (reach.contains(node)) checkRoute(pricing, starts, node);
            }
            int target = random.nextInt(nodes);
            var limited = graph.prices(List.of(target), starts, PricingTest::price);
            assertEquals(reach.contains(target), limited.price(target).isPresent());
            if (reach.contains(target)) checkRoute(limited, starts, target);
        }
    }

    @Test
    void aBatchMayUndercutWhatWasSettledBefore() {
        var builder = Implicatio.<String, Double>builder();
        // One log makes four planks, so planks end up cheaper than the log and than buying them.
        builder.edge(4.0, List.of(List.of("log")), List.of("plank"));
        builder.edge(1.0, List.of(List.of("plank", "bamboo")), List.of("stick"));
        var pricing = builder.build().prices(Map.of("log", 8.0, "plank", 7.0, "bamboo", 3.0),
            (yield, inputs, output) -> inputs[0] / yield);
        assertEquals(2, pricing.price("plank").orElseThrow());
        assertEquals(2, pricing.price("stick").orElseThrow());
        assertEquals(List.of("plank"), pricing.route(List.of("stick")).orElseThrow().get(1).inputs());
    }

    @Test
    void growthNeverPaysForItself() {
        var builder = Implicatio.<String, String>builder();
        builder.edge("copy", List.of(List.of("template"), List.of("gem")), List.of("template"));
        var pricing = builder.build().prices(Map.of("template", 100.0, "gem", 1.0), (edge, in, out) -> (in[0] + in[1]) / 2);
        assertEquals(100, pricing.price("template").orElseThrow());
        assertEquals(List.of(), pricing.route(List.of("template")).orElseThrow());
    }

    @Test
    void badPricesAreRejected() {
        var graph = Implicatio.<String, String>builder().build();
        assertThrows(IllegalArgumentException.class, () -> graph.prices(Map.of("a", -1.0), (e, in, out) -> 0));
        assertThrows(IllegalArgumentException.class, () -> graph.prices(Map.of("a", Double.NaN), (e, in, out) -> 0));
        assertEquals(5, graph.prices(Map.of("a", 5.0), (e, in, out) -> 0).price("a").orElseThrow());
    }
}
