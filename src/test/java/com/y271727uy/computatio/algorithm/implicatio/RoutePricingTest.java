package com.y271727uy.computatio.algorithm.implicatio;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RoutePricingTest {
    private record Edge(double cost, int yield) {}

    private static double price(Edge edge, double[] inputs, int output) { return (edge.cost() + Arrays.stream(inputs).sum()) / edge.yield(); }

    private static Set<Integer> pick(Random random, int nodes) {
        var result = new LinkedHashSet<>(Set.of(random.nextInt(nodes)));
        if (random.nextInt(3) == 0) result.add(random.nextInt(nodes));
        return result;
    }

    private static ImplicationGraph<Integer, Edge> graph(Random random, int nodes, int maxYield) {
        var graph = new ImplicationGraph<Integer, Edge>();
        for (int e = random.nextInt(4 * nodes); e > 0; e--) {
            var inputs = new ArrayList<Set<Integer>>();
            for (int i = random.nextInt(8) == 0 ? 0 : 1 + random.nextInt(3); i > 0; i--) inputs.add(pick(random, nodes));
            graph.add(new Edge(random.nextInt(5), 1 + random.nextInt(maxYield)), inputs, pick(random, nodes));
        }
        return graph;
    }

    /** Takes starts away in several rounds and compares with pricing from the beginning. */
    private static void compare(int seed, int samples, int maxYield) {
        var random = new Random(seed);
        int compared = 0, dearer = 0, cheaper = 0;
        for (int sample = 0; sample < samples; sample++) {
            int nodes = 2 + random.nextInt(14);
            var graph = graph(random, nodes, maxYield);
            var starts = new HashMap<Integer, Double>();
            for (int i = 1 + random.nextInt(7); i > 0; i--) starts.put(random.nextInt(nodes), (double) random.nextInt(4));
            var targets = random.nextBoolean() ? null : List.of(random.nextInt(nodes));
            var closure = targets == null ? null : graph.closure(targets).nodes();
            var pricing = RoutePricing.of(graph, targets, starts, RoutePricingTest::price);
            while (!starts.isEmpty()) {
                var gone = new ArrayList<Integer>();
                for (int start : List.copyOf(starts.keySet())) if (random.nextInt(3) == 0) gone.add(start);
                gone.forEach(starts::remove);
                // Those that are gone already, or never were there, do not matter.
                gone.add(random.nextInt(nodes));
                if (starts.containsKey(gone.get(gone.size() - 1))) gone.remove(gone.size() - 1);
                pricing.withoutStarts(gone);
                var fresh = RoutePricing.of(graph, targets, starts, RoutePricingTest::price);
                for (int node = 0; node < nodes; node++) {
                    if (closure != null && !closure.contains(node)) continue;
                    if (maxYield == 1) assertEquals(fresh.price(node), pricing.price(node));
                    assertEquals(fresh.price(node).isPresent(), pricing.price(node).isPresent());
                    if (pricing.price(node).isEmpty()) continue;
                    compared++;
                    double difference = pricing.price(node).orElseThrow() - fresh.price(node).orElseThrow();
                    if (difference > 1e-9) dearer++;
                    if (difference < -1e-9) cheaper++;
                    checkRoute(pricing, starts, node);
                }
            }
        }
        System.out.println("yield up to " + maxYield + ": compared " + compared + " dearer " + dearer + " cheaper " + cheaper);
        assertTrue(dearer * 100 < compared);
    }

    private static void checkRoute(RoutePricing<Integer, Edge> pricing, Map<Integer, Double> starts, int node) {
        var paid = new HashMap<>(starts);
        for (var step : pricing.route(List.of(node)).orElseThrow()) {
            double[] inputs = new double[step.inputs().size()];
            for (int i = 0; i < inputs.length; i++) {
                assertTrue(paid.containsKey(step.inputs().get(i)), "input used before it is available");
                inputs[i] = paid.get(step.inputs().get(i));
            }
            for (int output : outputs(pricing, step.edge())) paid.merge(output, price(step.edge(), inputs, output), Math::min);
        }
        assertTrue(paid.get(node) <= pricing.price(node).orElseThrow() + 1e-9);
    }

    private static List<Integer> outputs(RoutePricing<Integer, Edge> pricing, Edge edge) {
        var graph = pricing.graph();
        var result = new ArrayList<Integer>();
        for (int e = 0; e < graph.edgeCount(); e++) if (graph.values.get(e) == edge) for (int output : graph.outputs(e)) result.add(graph.nodes.get(output));
        return result;
    }

    @Test
    void takingStartsAwayIsLikeNeverHavingHadThem() { compare(11, 15_000, 1); }

    @Test
    void routesStayExecutableWhenEdgesMultiply() { compare(12, 15_000, 5); }
}
