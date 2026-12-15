package com.y271727uy.computatio.algorithm.ordium;

import java.util.ArrayList;
import java.util.List;

final class OrdiumNetwork {
    static final class Edge {
        final int from;
        final int to;
        long remaining;
        Edge reverse;

        private Edge(int from, int to, long remaining) {
            this.from = from;
            this.to = to;
            this.remaining = remaining;
        }

        long flow() { return reverse.remaining; }
    }

    private final List<List<Edge>> adjacency;
    private int edgeCount;

    OrdiumNetwork(int nodes) {
        adjacency = new ArrayList<>(nodes);
        for (int i = 0; i < nodes; i++) adjacency.add(new ArrayList<>());
    }

    int nodes() { return adjacency.size(); }

    int edgeCount() { return edgeCount; }

    List<Edge> edges(int node) { return adjacency.get(node); }


    Edge addEdge(int from, int to, long capacity) {
        var forward = new Edge(from, to, capacity);
        var reverse = new Edge(to, from, 0);
        forward.reverse = reverse;
        reverse.reverse = forward;
        adjacency.get(from).add(forward);
        adjacency.get(to).add(reverse);
        edgeCount++;
        return forward;
    }
}
