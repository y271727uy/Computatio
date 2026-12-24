package com.y271727uy.computatio.api.implicatio;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ImplicatioTest {
    private record Edge(int id, List<Set<Integer>> inputs, Set<Integer> outputs) {
        boolean fires(Set<Integer> have) {
            return inputs.stream().allMatch(options -> options.stream().anyMatch(have::contains));
        }
    }

    private static Implicatio<Integer, Edge> graph(List<Edge> edges) {
        var builder = Implicatio.<Integer, Edge>builder();
        for (Edge edge : edges) builder.edge(edge, edge.inputs(), edge.outputs());
        return builder.build();
    }

    private static Set<Integer> pick(Random random, int nodes, int least, int most) {
        var result = new LinkedHashSet<Integer>();
        for (int left = least + random.nextInt(most - least + 1); left > 0; left--) result.add(random.nextInt(nodes));
        return result;
    }

    private static List<Edge> randomEdges(Random random, int nodes) {
        var edges = new ArrayList<Edge>();
        for (int e = random.nextInt(16); e > 0; e--) {
            var inputs = new ArrayList<Set<Integer>>();
            for (int i = random.nextInt(4); i > 0; i--) inputs.add(pick(random, nodes, random.nextInt(12) == 0 ? 0 : 1, 2));
            // Hardly any edge comes for free, or everything would be reachable.
            if (inputs.isEmpty() && random.nextInt(4) > 0) inputs.add(pick(random, nodes, 1, 2));
            edges.add(new Edge(edges.size(), inputs, pick(random, nodes, 0, 2)));
        }
        return edges;
    }

    private static Set<Integer> bruteForce(List<Edge> edges, Collection<Integer> starts) {
        var have = new HashSet<>(starts);
        for (boolean changed = true; changed; ) {
            changed = false;
            for (Edge edge : edges) if (edge.fires(have)) changed |= have.addAll(edge.outputs());
        }
        return have;
    }

    private static Set<Integer> replay(List<Edge> route, Collection<Integer> starts) {
        var have = new HashSet<>(starts);
        for (Edge edge : route) {
            assertTrue(edge.fires(have), "edge fires before its inputs are available");
            have.addAll(edge.outputs());
        }
        return have;
    }

    @Test
    void copyingATemplateNeedsAFirstOne() {
        var builder = Implicatio.<String, String>builder();
        builder.edge("copy", List.of(List.of("template"), List.of("gem"), List.of("rock")), List.of("template"));
        builder.edge("tool", List.of(List.of("template"), List.of("ingot")), List.of("tool"));
        var graph = builder.build();

        var without = graph.reach(List.of("gem", "rock", "ingot"));
        assertFalse(without.contains("tool"));
        assertEquals(Optional.empty(), without.route("tool"));
        assertEquals(List.of(new Reach.Blocked<>("copy", List.of(0)), new Reach.Blocked<>("tool", List.of(0))),
            without.blocked());

        var with = graph.reach(List.of("template", "gem", "rock", "ingot"));
        assertEquals(Set.of("copy", "tool"), Set.copyOf(with.edges()));
        assertEquals(Optional.of(List.of("tool")), with.route("tool"));
        assertEquals(Optional.of(List.of()), with.route("template"));
        assertTrue(with.blocked().isEmpty());
    }

    @Test
    void edgesNeedEveryInputButOnlyOneOptionOfEach() {
        var builder = Implicatio.<String, String>builder();
        builder.edge("craft", List.of(List.of("oak", "birch"), List.of("stick")), List.of("sign", "scrap"));
        builder.edge("free", List.of(), List.of("water"));
        builder.edge("never", List.of(List.of()), List.of("nothing"));
        var graph = builder.build();
        assertEquals(List.of("birch", "stick", "water", "sign", "scrap"),
            List.copyOf(graph.reach(List.of("birch", "stick")).nodes()));
        assertFalse(graph.reach(List.of("oak", "birch")).contains("sign"));
        assertFalse(graph.reach(List.of("oak", "stick")).contains("nothing"));
        // Known to the caller only.
        assertEquals(Optional.of(List.of()), graph.reach(List.of("elsewhere")).route("elsewhere"));
    }

    @Test
    void matchesBruteForceAndRoutesReplay() {
        var random = new Random(20261223);
        for (int sample = 0; sample < 20_000; sample++) {
            int nodes = 1 + random.nextInt(10);
            var edges = randomEdges(random, nodes);
            var starts = pick(random, nodes, 0, 3);
            var expected = bruteForce(edges, starts);
            var reach = graph(edges).reach(starts);
            assertEquals(expected, reach.nodes());
            assertEquals(edges.stream().filter(edge -> edge.fires(expected)).toList().size(), reach.edges().size());
            replay(reach.edges(), starts);
            for (int node = 0; node < nodes; node++) {
                var route = reach.route(node);
                assertEquals(expected.contains(node), route.isPresent());
                if (route.isEmpty()) continue;
                assertEquals(route.get().size(), new HashSet<>(route.get()).size());
                assertTrue(replay(route.get(), starts).contains(node));
            }
            for (var blocked : reach.blocked()) {
                var inputs = blocked.edge().inputs();
                assertFalse(blocked.inputs().isEmpty());
                assertEquals(IntStream.range(0, inputs.size())
                    .filter(i -> inputs.get(i).stream().noneMatch(expected::contains)).boxed().toList(), blocked.inputs());
            }
            assertEquals(edges.size(), reach.edges().size() + reach.blocked().size());
        }
    }

    @Test
    void closureKeepsEverythingThatMatters() {
        var random = new Random(7);
        for (int sample = 0; sample < 10_000; sample++) {
            int nodes = 1 + random.nextInt(10);
            var edges = randomEdges(random, nodes);
            int target = random.nextInt(nodes);
            var closure = graph(edges).closure(List.of(target));
            var expected = new HashSet<>(Set.of(target));
            for (boolean changed = true; changed; ) {
                changed = false;
                for (Edge edge : edges) if (edge.outputs().stream().anyMatch(expected::contains)) {
                    for (var options : edge.inputs()) changed |= expected.addAll(options);
                }
            }
            assertEquals(expected, closure.nodes());
            assertEquals(edges.stream().filter(edge -> edge.outputs().stream().anyMatch(expected::contains)).toList(),
                closure.edges().stream().sorted((a, b) -> Integer.compare(a.id(), b.id())).toList());
            var starts = pick(random, nodes, 0, 3);
            assertEquals(graph(edges).reach(starts).contains(target), graph(closure.edges()).reach(starts).contains(target));
        }
    }

    @Test
    void partialAnswersAreNeverWrong() {
        var random = new Random(42);
        int early = 0, unknown = 0;
        for (int sample = 0; sample < 10_000; sample++) {
            int nodes = 1 + random.nextInt(10);
            var edges = randomEdges(random, nodes);
            var starts = pick(random, nodes, 0, 3);
            int target = random.nextInt(nodes);
            var truth = bruteForce(edges, starts).contains(target)
                ? Exploration.Answer.REACHABLE : Exploration.Answer.UNREACHABLE;
            var exploration = new Exploration<Integer, Edge>(List.of(target), (node, sink) -> {
                for (Edge edge : edges) if (edge.outputs().contains(node)) sink.edge(edge, edge.inputs(), edge.outputs());
            });
            do {
                for (int node = 0; node < nodes; node++) {
                    var answer = exploration.answer(node, starts);
                    if (answer != Exploration.Answer.UNKNOWN) assertEquals(bruteForce(edges, starts).contains(node),
                        answer == Exploration.Answer.REACHABLE);
                }
                if (exploration.complete()) break;
                if (exploration.answer(target, starts) == Exploration.Answer.UNKNOWN) unknown++;
                else early++;
                exploration.expand(1);
            } while (true);
            assertEquals(truth, exploration.answer(target, starts));
            var closure = graph(edges).closure(List.of(target));
            assertEquals(closure.edges().size(), exploration.graph().edgeCount());
            assertEquals(closure.nodes().size(), exploration.askedCount());
        }
        assertTrue(early > 0 && unknown > 0);
    }

    @Test
    void aFailingSourceCanBeAskedAgain() {
        var fail = new boolean[]{true};
        var exploration = new Exploration<String, String>(List.of("b"), (node, sink) -> {
            if (!node.equals("b")) return;
            sink.edge("edge", List.of(List.of("a")), List.of("b"));
            if (fail[0]) throw new IllegalStateException();
        });
        assertThrows(IllegalStateException.class, () -> exploration.expand(9));
        assertEquals(Exploration.Answer.UNKNOWN, exploration.answer("b", List.of()));
        fail[0] = false;
        assertTrue(exploration.expand(9));
        assertEquals(1, exploration.graph().edgeCount());
        assertEquals(Exploration.Answer.UNREACHABLE, exploration.answer("b", List.of()));
        assertEquals(Exploration.Answer.REACHABLE, exploration.answer("b", List.of("a")));
        assertEquals(Exploration.Answer.UNKNOWN, exploration.answer("never mentioned", List.of("a")));
    }

    @Test
    void builtGraphsDoNotChangeAndBadEdgesLeaveNoTrace() {
        var builder = Implicatio.<String, String>builder();
        builder.edge("first", List.of(List.of("a")), List.of("b"));
        var graph = builder.build();
        var bad = new ArrayList<String>();
        bad.add(null);
        assertThrows(NullPointerException.class, () -> builder.edge("bad", List.of(List.of("c")), bad));
        assertEquals(2, builder.build().nodeCount());
        builder.edge("second", List.of(List.of("b")), List.of("c"));
        assertEquals(1, graph.edgeCount());
        assertFalse(graph.reach(List.of("a")).contains("c"));
        assertTrue(builder.build().reach(List.of("a")).contains("c"));
        assertThrows(UnsupportedOperationException.class, () -> graph.reach(List.of("a")).nodes().clear());
    }

    @Test
    void deepChainsNeedNoRecursion() {
        int depth = 200_000;
        var builder = Implicatio.<Integer, Integer>builder();
        for (int i = depth; i > 0; i--) builder.edge(i, List.of(List.of(i - 1), List.of(0)), List.of(i));
        var graph = builder.build();
        var route = graph.reach(List.of(0)).route(depth).orElseThrow();
        assertEquals(depth, route.size());
        assertEquals(1, route.get(0));
        assertEquals(depth, graph.closure(List.of(depth)).edges().size());
    }
}
