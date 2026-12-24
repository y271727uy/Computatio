package com.y271727uy.computatio.algorithm.implicatio;

import java.util.AbstractList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Answer of {@link ImplicationGraph#reach}. Edges added to the graph afterwards do not change it. */
public final class ForwardReach<N, E> {
    static final int UNREACHED = -2;
    static final int START = -1;

    /** An edge which cannot fire, with the positions of its unsatisfied inputs. */
    public record Blocked<E>(E edge, List<Integer> inputs) {}

    private final ImplicationGraph<N, E> graph;
    private final Set<N> reached;
    // By node: the edge which yielded it first.
    private final int[] producer;
    private final int[] firstInput;
    // By input: the option which satisfied it first, or -1.
    private final int[] choice;
    private final int[] fired;

    ForwardReach(ImplicationGraph<N, E> graph, Set<N> reached, int[] producer, int[] firstInput, int[] choice, int[] fired) {
        this.graph = graph;
        this.reached = Collections.unmodifiableSet(reached);
        this.producer = producer;
        this.firstInput = firstInput;
        this.choice = choice;
        this.fired = fired;
    }

    public boolean contains(N node) { return reached.contains(node); }

    public Set<N> nodes() { return reached; }

    public List<E> edges() {
        // Edges are never taken away from a graph, so there is no need for a copy.
        return new AbstractList<>() {
            @Override
            public E get(int index) { return graph.values.get(fired[index]); }

            @Override
            public int size() { return fired.length; }
        };
    }

    public Optional<List<E>> route(N target) {
        if (!reached.contains(target)) return Optional.empty();
        Integer id = graph.find(target);
        if (id == null || id >= producer.length || producer[id] == START) return Optional.of(List.of());
        boolean[] needed = new boolean[firstInput.length - 1];
        ArrayDeque<Integer> open = new ArrayDeque<>();
        needed[producer[id]] = true;
        open.add(producer[id]);
        while (!open.isEmpty()) {
            int edge = open.poll();
            for (int input = firstInput[edge]; input < firstInput[edge + 1]; input++) {
                int maker = producer[choice[input]];
                if (maker == START || needed[maker]) continue;
                needed[maker] = true;
                open.add(maker);
            }
        }
        // An option is reached before the edge it satisfies fires, so firing order is executable.
        List<E> result = new ArrayList<>();
        for (int edge : fired) if (needed[edge]) result.add(graph.values.get(edge));
        return Optional.of(Collections.unmodifiableList(result));
    }

    public List<Blocked<E>> blocked() {
        boolean[] done = new boolean[firstInput.length - 1];
        for (int edge : fired) done[edge] = true;
        List<Blocked<E>> result = new ArrayList<>();
        for (int edge = 0; edge < done.length; edge++) {
            if (done[edge]) continue;
            int from = firstInput[edge];
            List<Integer> missing = new ArrayList<>();
            for (int input = from; input < firstInput[edge + 1]; input++) if (choice[input] < 0) missing.add(input - from);
            result.add(new Blocked<>(graph.values.get(edge), Collections.unmodifiableList(missing)));
        }
        return Collections.unmodifiableList(result);
    }
}
