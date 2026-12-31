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
        int tierFrom, tierTo;
        int maker, process, input, option;
        int[] choice;

        Visit(int node, int from) {
            this.node = node;
            this.tierFrom = from;
            this.tierTo = from;
        }
    }

    private final Model<?, ?> model;
    private final boolean prioritized;
    // The processes that yield node n are makers[first[n]] to makers[first[n + 1] - 1], sorted by descending priority.
    private final int[] first, makers;

    FirstRoute(Model<?, ?> model, Set<Integer> dead) {
        this.model = model;
        this.prioritized = model.hasDifferentPriorities();
        first = new int[model.nodes.size() + 1];
        for (int p = 0; p < model.processes.size(); p++) {
            if (dead.contains(p)) continue;
            for (int output : model.processes.get(p).outputs()) first[output + 1]++;
        }
        for (int n = 1; n < first.length; n++) first[n] += first[n - 1];
        makers = new int[first[first.length - 1]];
        int[] next = first.clone();
        for (int p = 0; p < model.processes.size(); p++) {
            if (dead.contains(p)) continue;
            for (int output : model.processes.get(p).outputs()) makers[next[output]++] = p;
        }
        if (prioritized) {
            for (int n = 0; n < model.nodes.size(); n++) sortByPriorityDesc(first[n], first[n + 1]);
        }
    }

    /** Stable insertion sort of makers[from..to) by descending process priority. */
    private void sortByPriorityDesc(int from, int to) {
        for (int i = from + 1; i < to; i++) {
            int p = makers[i];
            int prio = model.processes.get(p).priority();
            int j = i - 1;
            while (j >= from && model.processes.get(makers[j]).priority() < prio) {
                makers[j + 1] = makers[j];
                j--;
            }
            makers[j + 1] = p;
        }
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
        stack.add(new Visit(target, first[target]));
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
                    int nextNode = each[visit.option++];
                    states[nextNode] = State.OPEN;
                    stack.add(new Visit(nextNode, first[nextNode]));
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

    /**
     * The next process to try for a node: higher priority tiers go first; within each tier those whose inputs are all
     * at hand go before those requiring sub-crafting. -1 if none is left.
     */
    private int next(Visit visit, Set<Integer> exhausted, State[] states, int[][] choices) {
        int end = first[visit.node + 1];
        while (true) {
            int tierCount = visit.tierTo - visit.tierFrom;
            if (tierCount == 0 || visit.maker >= 2 * tierCount) {
                if (visit.tierTo >= end) return -1;
                visit.tierFrom = visit.tierTo;
                if (!prioritized) {
                    visit.tierTo = end;
                } else {
                    int prio = model.processes.get(makers[visit.tierFrom]).priority();
                    int t = visit.tierFrom + 1;
                    while (t < end && model.processes.get(makers[t]).priority() == prio) t++;
                    visit.tierTo = t;
                }
                visit.maker = 0;
                tierCount = visit.tierTo - visit.tierFrom;
            }
            boolean later = visit.maker >= tierCount;
            int p = makers[visit.tierFrom + visit.maker++ % tierCount];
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
    }

    /** Which option is in stock or has been made, or -1. */
    private int available(int[] options, Set<Integer> exhausted, State[] states) {
        for (int k = 0; k < options.length; k++) if (model.stock[options[k]].signum() > 0 && !exhausted.contains(options[k])) return k;
        for (int k = 0; k < options.length; k++) if (states[options[k]] == State.MADE) return k;
        return -1;
    }
}
