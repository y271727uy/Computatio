package com.y271727uy.computatio.algorithm.dispensatio;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Goes back from what is wanted and takes the first process that works for each node. Those whose inputs are at hand
 * go first, otherwise the given order counts. Only sees the part of a problem that it comes across, and may miss
 * routes where processes depend on each other.
 */
final class FirstRoute {
    private enum State { NEW, OPEN, MADE, FAILED }

    /** A node being made, with the process that is tried at the moment and what was chosen for its inputs so far. */
    private static final class Visit {
        final int node;
        int maker, process, input, option;
        int[] choice;

        Visit(int node) { this.node = node; }
    }

    private final Model<?, ?> model;
    // The processes that yield node n are makers[first[n]] to makers[first[n + 1] - 1].
    private final int[] first, makers;

    FirstRoute(Model<?, ?> model) {
        this.model = model;
        first = new int[model.nodes.size() + 1];
        for (var process : model.processes) for (int output : process.outputs()) first[output + 1]++;
        for (int n = 1; n < first.length; n++) first[n] += first[n - 1];
        makers = new int[first[first.length - 1]];
        int[] next = first.clone();
        for (int p = 0; p < model.processes.size(); p++) for (int output : model.processes.get(p).outputs()) makers[next[output]++] = p;
    }

    /** Shares of single executions, suppliers first, or null. Stock of the exhausted nodes is not enough by itself. */
    List<Allotment.Share> find(Collection<Integer> wanted, Set<Integer> exhausted) {
        var states = new State[model.nodes.size()];
        Arrays.fill(states, State.NEW);
        int[] producer = new int[states.length];
        int[][] choices = new int[model.processes.size()][];
        var made = new ArrayList<Integer>();
        for (int target : wanted) if (!make(target, exhausted, states, producer, choices, made)) return null;

        // Attempts that were given up have left some behind.
        var needed = new HashSet<>(wanted);
        var used = new HashSet<Integer>();
        var result = new ArrayList<Allotment.Share>();
        for (int i = made.size() - 1; i >= 0; i--) {
            int node = made.get(i), p = producer[node];
            if (!needed.contains(node) || !used.add(p)) continue;
            int[][] options = model.processes.get(p).options();
            var parts = new double[options.length][];
            for (int s = 0; s < parts.length; s++) {
                parts[s] = new double[options[s].length];
                parts[s][choices[p][s]] = 1;
                needed.add(options[s][choices[p][s]]);
            }
            result.add(new Allotment.Share(p, 1, parts));
        }
        Collections.reverse(result);
        return result;
    }

    private boolean make(int target, Set<Integer> exhausted, State[] states, int[] producer, int[][] choices, List<Integer> made) {
        if (states[target] == State.MADE) return true;
        if (states[target] == State.FAILED) return false;
        var stack = new ArrayList<Visit>();
        stack.add(new Visit(target));
        states[target] = State.OPEN;
        while (!stack.isEmpty()) {
            var visit = stack.get(stack.size() - 1);
            int p = visit.choice != null ? visit.process : next(visit, exhausted, states, choices);
            if (p < 0) {
                states[visit.node] = State.FAILED;
                stack.remove(stack.size() - 1);
                continue;
            }
            int[][] options = model.processes.get(p).options();
            if (choices[p] == null && visit.input < options.length) {
                int[] each = options[visit.input];
                int chosen = available(each, exhausted, states);
                if (chosen >= 0) {
                    visit.choice[visit.input++] = chosen;
                    visit.option = 0;
                    continue;
                }
                while (visit.option < each.length && states[each[visit.option]] != State.NEW) visit.option++;
                if (visit.option < each.length) {
                    states[each[visit.option]] = State.OPEN;
                    stack.add(new Visit(each[visit.option++]));
                } else visit.choice = null;
                continue;
            }
            // Making an input may have settled on the same process for another output meanwhile.
            if (choices[p] == null) choices[p] = visit.choice;
            producer[visit.node] = p;
            states[visit.node] = State.MADE;
            made.add(visit.node);
            stack.remove(stack.size() - 1);
        }
        return states[target] == State.MADE;
    }

    /** The next process to try for a node: at first those whose inputs are all at hand, then the others. -1 if none is left. */
    private int next(Visit visit, Set<Integer> exhausted, State[] states, int[][] choices) {
        int from = first[visit.node], count = first[visit.node + 1] - from;
        while (visit.maker < 2 * count) {
            boolean later = visit.maker >= count;
            int p = makers[from + visit.maker++ % count];
            var process = model.processes.get(p);
            if (Allotment.net(process, visit.node).signum() <= 0) continue;
            boolean ready = true;
            for (int s = 0; s < process.options().length && ready; s++) ready = available(process.options()[s], exhausted, states) >= 0;
            if (ready == later) continue;
            visit.process = p;
            visit.choice = new int[process.options().length];
            visit.input = 0;
            visit.option = 0;
            return p;
        }
        return -1;
    }

    /** Which option is in stock or has been made, or -1. */
    private int available(int[] options, Set<Integer> exhausted, State[] states) {
        for (int k = 0; k < options.length; k++) if (model.stock[options[k]].signum() > 0 && !exhausted.contains(options[k])) return k;
        for (int k = 0; k < options.length; k++) if (states[options[k]] == State.MADE) return k;
        return -1;
    }
}
