package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Tries single executions one after another, cheapest first. Made for the few executions with which a scarce loop
 * gets going, where shares are of no use. If it runs out of possibilities, there is no solution.
 */
final class Search {
    private static final int MAX_STATES = 3_000;
    private static final int MAX_PROCESSES = 64;
    private static final int MAX_NODES = 64;
    private static final int MAX_MIXTURES = 256;
    private static final int MAX_TRIED = 2_000;
    // Each state holds a whole stock, so this bounds the memory.
    private static final int MAX_OPEN = 20_000;
    private static final long MAX_AMOUNT = 1L << 40;

    private record Stock(long[] amounts) {
        @Override
        public boolean equals(Object other) { return other instanceof Stock stock && Arrays.equals(amounts, stock.amounts); }

        @Override
        public int hashCode() { return Arrays.hashCode(amounts); }
    }

    private record State(PlannerAmount cost, int depth, Stock stock, State before, int process, long[][] used) {}

    private final Model<?, ?> model;
    private final List<Integer> usable;
    private final PriorityQueue<State> open = new PriorityQueue<>((a, b) -> {
        int byCost = a.cost.compareTo(b.cost);
        return byCost != 0 ? byCost : Integer.compare(a.depth, b.depth);
    });
    private final Set<Stock> done = new HashSet<>();
    // Amounts tried for the current process.
    private int tried;
    // Whether something was left out.
    private boolean cut;
    private List<Schedule.Round> found;
    private PlannerAmount cost;

    private Search(Model<?, ?> model, List<Integer> usable) {
        this.model = model;
        this.usable = usable;
        long[] stock = new long[model.nodes.size()];
        for (int n = 0; n < stock.length; n++) stock[n] = model.stock[n].longValueExact();
        open.add(new State(PlannerAmount.ZERO, 0, new Stock(stock), null, -1, null));
    }

    /** Null if the problem is too large. */
    static Search of(Model<?, ?> model, List<Integer> usable) {
        if (usable.size() > MAX_PROCESSES || model.nodes.size() > MAX_NODES) return null;
        for (int n = 0; n < model.nodes.size(); n++) if (large(model.stock[n]) || large(model.demand[n])) return null;
        for (int p : usable) {
            for (var need : model.processes.get(p).needs()) if (large(need)) return null;
            for (var yield : model.processes.get(p).yields()) if (large(yield)) return null;
        }
        return new Search(model, usable);
    }

    private static boolean large(PlannerAmount amount) { return amount.compareTo(PlannerAmount.of(MAX_AMOUNT)) > 0; }

    /** The solution, or null. */
    List<Schedule.Round> found() { return found; }

    PlannerAmount cost() { return cost; }

    /** Whether everything possible has been tried. */
    boolean exhausted() { return found == null && open.isEmpty() && !cut; }

    /** Looks at one more state. False once finished. */
    boolean step() {
        var state = open.poll();
        if (state == null || done.size() >= MAX_STATES) {
            cut |= state != null;
            return false;
        }
        if (!done.add(state.stock)) return true;
        boolean met = true;
        for (int n = 0; n < state.stock.amounts.length && met; n++) met = state.stock.amounts[n] >= model.demand[n].longValueExact();
        if (met) {
            cost = state.cost;
            found = new ArrayList<>();
            for (; state.before != null; state = state.before) {
                var used = Arrays.stream(state.used).map(each -> Arrays.stream(each).mapToObj(PlannerAmount::of).toArray(PlannerAmount[]::new)).toArray(PlannerAmount[][]::new);
                found.add(new Schedule.Round(List.of(new Schedule.Step(state.process, PlannerAmount.ONE, used)), PlannerAmount.ONE));
            }
            Collections.reverse(found);
            return false;
        }
        for (int p : usable) {
            var process = model.processes.get(p);
            long[][] used = new long[process.needs().length][];
            for (int s = 0; s < used.length; s++) used[s] = new long[process.options()[s].length];
            int before = open.size();
            tried = 0;
            mix(state, p, process, 0, 0, used.length == 0 ? 0 : process.needs()[0].longValueExact(), state.stock.amounts.clone(), used, Math.min(before + MAX_MIXTURES, MAX_OPEN));
        }
        return true;
    }

    /** Every way to take {@code left} for input {@code s} from its options {@code k} and later, and so on. */
    private void mix(State state, int p, Model.Process process, int s, int k, long left, long[] have, long[][] used, int most) {
        if (open.size() >= most) {
            cut = true;
            return;
        }
        if (s == used.length) {
            long[] after = have.clone();
            for (int o = 0; o < process.outputs().length; o++) after[process.outputs()[o]] += process.yields()[o].longValueExact();
            var stock = new Stock(after);
            if (done.contains(stock)) return;
            long[][] copy = new long[used.length][];
            for (int i = 0; i < copy.length; i++) copy[i] = used[i].clone();
            open.add(new State(state.cost.add(process.cost()), state.depth + 1, stock, state, p, copy));
            return;
        }
        int node = process.options()[s][k];
        boolean last = k == used[s].length - 1;
        // The later options have to provide the rest.
        long rest = 0;
        for (int later = k + 1; later < used[s].length && rest < left; later++) rest += have[process.options()[s][later]];
        for (long take = Math.min(left, have[node]); take >= Math.max(0, left - rest); take--) {
            if (open.size() >= most || ++tried > MAX_TRIED) {
                cut = true;
                return;
            }
            used[s][k] = take;
            have[node] -= take;
            if (last) mix(state, p, process, s + 1, 0, s + 1 < used.length ? process.needs()[s + 1].longValueExact() : 0, have, used, most);
            else mix(state, p, process, s, k + 1, left - take, have, used, most);
            have[node] += take;
        }
        used[s][k] = 0;
    }
}
