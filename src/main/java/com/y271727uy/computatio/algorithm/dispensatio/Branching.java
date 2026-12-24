package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.implicatio.ForwardReach;
import com.y271727uy.computatio.algorithm.linear.SimplexSolver;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;

/**
 * Looks for whole numbers of executions where shares do not round well: if a process should be executed two and a half
 * times, it is either executed at most twice or at least three times (Land and Doig 1960). Once all executions are
 * whole, dividing them between options is a transport problem, whose corners are whole as well.
 */
final class Branching {
    private static final int PIVOTS_PER_STEP = 16;
    private static final int MAX_BRANCHES = 200;
    private static final int MAX_IMPROVING = 50;
    // Nine of ten successes take a quarter of this at most.
    private static final long MAX_EFFORT = 2_000_000;
    private static final long MAX_IMPROVING_EFFORT = 200_000;
    // Fractions below this are errors of the calculation.
    private static final BigInteger HAIR = BigInteger.ONE.shiftLeft(Balance.BITS - 24);

    /** One more limit on how often a process is executed. */
    private record Branch(Branch before, int process, boolean most, BigInteger times) {}

    final Balance balance;
    private final int processes;
    private final double[] costs;
    private double cheaperThan = Double.MAX_VALUE;
    private final Deque<Branch> open = new ArrayDeque<>();
    private Branch current;
    private boolean running = true;
    private int left = MAX_BRANCHES;
    private long maxEffort = MAX_EFFORT;
    // Whether something was given up without a proof.
    private boolean cut;

    Branching(Model<?, ?> model, ForwardReach<Integer, Integer> reach, List<Integer> usable, List<Integer> targets, double unit) {
        balance = new Balance(model, reach, usable, model.demand, targets, unit, true, true);
        processes = usable.size();
        costs = usable.stream().mapToDouble(p -> model.processes.get(p).cost()).toArray();
    }

    long effort() { return balance.linear.effort(); }

    boolean done() { return !running && open.isEmpty(); }

    /** Whether it is proven that there is no solution. */
    boolean exhausted() { return done() && !cut; }

    /** For a result of {@link #step} that turned out to be of no use. */
    void reject() { cut = true; }

    /** From now on, only cheaper solutions are of interest. */
    void improve(double cost) {
        cheaperThan = cost;
        left = Math.min(left, MAX_IMPROVING);
        maxEffort = Math.min(maxEffort, effort() + MAX_IMPROVING_EFFORT);
    }

    /** Does a small piece of work. The amounts of {@link Balance#exactly} if all executions are whole, or else null. */
    BigInteger[] step() {
        if (!running) {
            enter(open.pop());
            running = true;
        }
        for (int i = 0; i < PIVOTS_PER_STEP; i++) if (!balance.linear.step()) break;
        if (effort() > maxEffort) {
            giveUp();
            return null;
        }
        if (balance.linear.status() == SimplexSolver.Status.RUNNING) return null;
        running = false;
        if (balance.linear.status() == SimplexSolver.Status.OPTIMAL) {
            double[] values = balance.linear.values();
            double cost = 0, largest = 0, off = 1e-4;
            int chosen = -1;
            for (int j = 0; j < processes; j++) {
                double times = values[j] * balance.unit;
                cost += times * costs[j];
                largest = Math.max(largest, times);
                if (Math.abs(times - Math.rint(times)) > off) {
                    off = Math.abs(times - Math.rint(times));
                    chosen = j;
                }
            }
            // Costs are whole, so anything better is better by one.
            if (cost > cheaperThan - 1 + 1e-6 * Math.max(1, cost)) return null;
            if (chosen >= 0 && largest < 1e6) {
                double times = values[chosen] * balance.unit;
                divide(chosen, BigInteger.valueOf((long) Math.floor(times)), Math.rint(times) > times);
                return null;
            }
        }
        var exact = balance.linear.status() == SimplexSolver.Status.OPTIMAL ? balance.exactly() : null;
        if (exact == null) {
            cut = cut || balance.linear.status() != SimplexSolver.Status.INFEASIBLE || !balance.proven();
            return null;
        }
        int chosen = -1;
        BigInteger furthest = HAIR;
        for (int j = 0; j < processes; j++) {
            var off = exact[j].subtract(nearest(exact[j]).shiftLeft(Balance.BITS)).abs();
            if (off.compareTo(furthest) > 0) {
                furthest = off;
                chosen = j;
            }
        }
        if (chosen < 0) return exact;
        var below = exact[chosen].shiftRight(Balance.BITS);
        divide(chosen, below, nearest(exact[chosen]).compareTo(below) > 0);
        return null;
    }

    private void divide(int chosen, BigInteger below, boolean up) {
        if (--left < 0) {
            giveUp();
            return;
        }
        var most = new Branch(current, chosen, true, below);
        var least = new Branch(current, chosen, false, below.add(BigInteger.ONE));
        // The nearer one first.
        open.push(up ? most : least);
        open.push(up ? least : most);
    }

    private void giveUp() {
        running = false;
        open.clear();
        cut = true;
    }

    private static BigInteger nearest(BigInteger exact) { return exact.add(BigInteger.ONE.shiftLeft(Balance.BITS - 1)).shiftRight(Balance.BITS); }

    private void enter(Branch next) {
        for (var each = current; each != null; each = each.before) balance.bound(each.process, each.most, null);
        // Later limits on the same process are the tighter ones.
        var set = new HashSet<Integer>();
        for (var each = next; each != null; each = each.before) {
            if (set.add(2 * each.process + (each.most ? 1 : 0))) balance.bound(each.process, each.most, each.times);
        }
        current = next;
    }
}
