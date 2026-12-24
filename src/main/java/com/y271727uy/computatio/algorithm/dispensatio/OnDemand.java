package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Orders the executions of one group by making each input right before it is used. Executing whatever is possible may
 * put the only container to a use that leads nowhere for now; this way it is only taken for what comes next.
 */
final class OnDemand {
    private static final int MAX_DEPTH = 200;

    private final Model<?, ?> model;
    private final Map<Integer, PlannerAmount> left;
    private final Map<Integer, PlannerAmount[][]> quota;
    // Without what is held for an execution whose other inputs are still being made.
    private final PlannerAmount[] have;
    private final Map<Integer, List<Integer>> makers = new HashMap<>();
    private final Set<Integer> active = new HashSet<>();
    private List<Schedule.Step> steps;
    private int work;

    /** The arguments are changed along with every lap. */
    OnDemand(Model<?, ?> model, List<Integer> group, Map<Integer, PlannerAmount> left, Map<Integer, PlannerAmount[][]> quota, PlannerAmount[] have) {
        this.model = model;
        this.left = left;
        this.quota = quota;
        this.have = have;
        work = 5_000 + 200 * group.size();
        for (int p : group) for (int output : model.processes.get(p).outputs()) {
            if (Allotment.net(model.processes.get(p), output).signum() > 0) makers.computeIfAbsent(output, x -> new ArrayList<>()).add(p);
        }
    }

    /** One execution of the first process that allows it, after all that it takes to get there. Empty if there is none. */
    List<Schedule.Step> lap(List<Integer> consumersFirst) {
        steps = new ArrayList<>();
        for (int p : consumersFirst) if (left.get(p).signum() > 0 && execute(p, PlannerAmount.ONE)) break;
        return steps;
    }

    private boolean execute(int p, PlannerAmount times) {
        if (--work < 0 || active.size() >= MAX_DEPTH || !active.add(p)) return false;
        var process = model.processes.get(p);
        int mark = steps.size();
        var order = new ArrayList<Integer>();
        boolean done = false;
        // What cannot be made while the others are held goes first the next time.
        for (int attempt = 0; attempt <= process.needs().length && !done; attempt++) {
            var wanted = wanted(process, quota.get(p), times);
            if (wanted == null) break;
            for (int node : wanted.keySet()) if (!order.contains(node)) order.add(node);
            var held = new HashMap<Integer, PlannerAmount>();
            int failed = -1;
            for (int node : order) {
                var amount = wanted.get(node);
                if (amount == null) continue;
                if (!obtain(node, amount)) {
                    failed = node;
                    break;
                }
                have[node] = have[node].subtract(amount);
                held.put(node, amount);
            }
            held.forEach((node, amount) -> have[node] = have[node].add(amount));
            if (failed < 0) {
                var step = Schedule.largest(process, p, times, quota.get(p), have);
                if (step != null && step.times().equals(times)) {
                    record(step);
                    done = true;
                    break;
                }
            }
            undo(mark);
            if (failed < 0 || order.get(0) == failed) break;
            order.remove((Integer) failed);
            order.add(0, failed);
        }
        active.remove(p);
        return done;
    }

    /** What to take from which node, from what is there if possible. Null if the shares do not provide for it. */
    private Map<Integer, PlannerAmount> wanted(Model.Process process, PlannerAmount[][] quota, PlannerAmount times) {
        var wanted = new LinkedHashMap<Integer, PlannerAmount>();
        for (int s = 0; s < quota.length; s++) {
            int[] options = process.options()[s];
            var need = process.needs()[s].multiply(times);
            if (options.length == 1) {
                wanted.merge(options[0], need, PlannerAmount::add);
                continue;
            }
            var taken = new PlannerAmount[options.length];
            for (int k = 0; k < options.length; k++) {
                var free = have[options[k]].subtract(wanted.getOrDefault(options[k], PlannerAmount.ZERO)).max(PlannerAmount.ZERO);
                taken[k] = need.min(quota[s][k]).min(free);
                need = need.subtract(taken[k]);
            }
            for (int k = 0; k < options.length; k++) {
                var more = need.min(quota[s][k].subtract(taken[k]));
                need = need.subtract(more);
                var sum = taken[k].add(more);
                if (sum.signum() > 0) wanted.merge(options[k], sum, PlannerAmount::add);
            }
            if (need.signum() > 0) return null;
        }
        return wanted;
    }

    private boolean obtain(int node, PlannerAmount amount) {
        while (have[node].compareTo(amount) < 0) {
            boolean made = false;
            for (int p : makers.getOrDefault(node, List.of())) {
                if (left.get(p).signum() <= 0) continue;
                var count = amount.subtract(have[node]).ceilDiv(Allotment.net(model.processes.get(p), node)).min(left.get(p));
                // All at once if possible, or else one by one.
                made = execute(p, count) || !count.equals(PlannerAmount.ONE) && execute(p, PlannerAmount.ONE);
                if (made) break;
            }
            if (!made) return false;
        }
        return true;
    }

    private void record(Schedule.Step step) {
        Schedule.apply(model, step, PlannerAmount.ONE, have);
        Schedule.take(step, PlannerAmount.ONE, left, quota);
        steps.add(step);
    }

    private void undo(int mark) {
        var back = PlannerAmount.ONE.negate();
        while (steps.size() > mark) {
            var step = steps.remove(steps.size() - 1);
            Schedule.apply(model, step, back, have);
            Schedule.take(step, back, left, quota);
        }
    }
}
