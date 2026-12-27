package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Puts executions into an order in which nothing is used before it is there. */
final class Schedule {
    private static final int MAX_ROUNDS = 2_000;

    /** {@code times} executions at once, with the amount taken from each option of each input. */
    record Step(int process, PlannerAmount times, PlannerAmount[][] used) {}

    /** Steps to do in order, {@code times} times over. */
    record Round(List<Step> steps, PlannerAmount times) {}

    /** A group whose processes could not be executed any more, and the amounts that would have allowed one more execution. */
    static final class Stuck {
        final Set<Integer> processes = new LinkedHashSet<>();
        final Map<Integer, PlannerAmount> lacking = new HashMap<>();

        Stuck copy() {
            var copy = new Stuck();
            copy.processes.addAll(processes);
            copy.lacking.putAll(lacking);
            return copy;
        }
    }

    private enum Manner { SUPPLIERS_FIRST, CONSUMERS_FIRST, EVENLY, ON_DEMAND }

    private Schedule() {
    }

    /**
     * Null if no order was found, which does not mean that there is none. Then {@code stuck} receives every
     * group that could not go on by itself, supposing that those before it could.
     */
    static List<Round> of(Model<?, ?> model, Allotment allotment, List<Stuck> stuck) {
        var have = model.stock.clone();
        var rounds = new ArrayList<Round>();
        boolean complete = true;
        for (var group : allotment.groups) {
            var order = new ArrayList<Integer>();
            for (int p : group) if (allotment.times.get(p).signum() > 0) order.add(p);
            if (order.isEmpty()) continue;
            boolean done = false;
            var reason = new Stuck();
            for (var manner : Manner.values()) {
                var trial = have.clone();
                var found = attempt(model, allotment, new ArrayList<>(order), manner, trial,
                    manner == Manner.SUPPLIERS_FIRST ? reason : new Stuck());
                if (found == null) continue;
                rounds.addAll(found);
                have = trial;
                done = true;
                break;
            }
            if (done) continue;
            complete = false;
            stuck.add(reason);
            for (int p : order) apply(model, new Step(p, allotment.times.get(p), allotment.uses.get(p)), PlannerAmount.ONE, have);
        }
        return !complete ? null : finalStock(model, rounds) == null ? null : rounds;
    }

    private static List<Round> attempt(Model<?, ?> model, Allotment allotment, List<Integer> order, Manner manner, PlannerAmount[] have,
            Stuck stuck) {
        var share = new HashMap<Integer, PlannerAmount>();
        PlannerAmount common = PlannerAmount.ZERO;
        for (int p : order) common = common.gcd(allotment.times.get(p));
        if (manner == Manner.CONSUMERS_FIRST || manner == Manner.ON_DEMAND) Collections.reverse(order);
        // Without a common divisor, approximate a lap by the least frequent process.
        if (manner == Manner.EVENLY && common.equals(PlannerAmount.ONE)) {
            common = allotment.times.get(order.get(0));
            for (int p : order) common = common.min(allotment.times.get(p));
        }
        for (int p : order) share.put(p, manner == Manner.EVENLY ? allotment.times.get(p).ceilDiv(common) : allotment.times.get(p));

        var left = new HashMap<Integer, PlannerAmount>();
        var quota = new HashMap<Integer, PlannerAmount[][]>();
        for (int p : order) {
            left.put(p, allotment.times.get(p));
            var uses = allotment.uses.get(p).clone();
            for (int s = 0; s < uses.length; s++) uses[s] = uses[s].clone();
            quota.put(p, uses);
        }
        var onDemand = manner == Manner.ON_DEMAND ? new OnDemand(model, order, left, quota, have) : null;
        // Laps that suit the executions soon repeat. Otherwise this goes on forever with next to nothing done in each.
        int most = manner == Manner.EVENLY || manner == Manner.ON_DEMAND ? 100 + 2 * order.size() : MAX_ROUNDS;
        var rounds = new ArrayList<Round>();
        while (!order.isEmpty()) {
            if (rounds.size() >= most) return null;
            var before = manner == Manner.SUPPLIERS_FIRST ? have.clone() : null;
            var steps = onDemand != null ? onDemand.lap(order) : new ArrayList<Step>();
            if (onDemand == null) for (int p : order) {
                var step = largest(model.processes.get(p), p, left.get(p).min(share.get(p)), quota.get(p), have);
                if (step == null) continue;
                steps.add(step);
                apply(model, step, PlannerAmount.ONE, have);
            }
            if (steps.isEmpty()) {
                stuck.processes.addAll(order);
                for (int p : order) lack(model.processes.get(p), quota.get(p), have, stuck.lacking);
                return null;
            }
            if (onDemand == null) for (var step : steps) take(step, PlannerAmount.ONE, left, quota);

            // The same again, as often as stock and what is left to do allow.
            PlannerAmount more = null;
            var once = new HashMap<Integer, Step>();
            for (var step : steps) once.merge(step.process, step, Schedule::sum);
            for (var step : once.values()) {
                more = least(more, left.get(step.process).divide(step.times));
                for (int s = 0; s < step.used.length; s++) for (int k = 0; k < step.used[s].length; k++) {
                    if (step.used[s][k].signum() > 0) more = least(more, quota.get(step.process)[s][k].divide(step.used[s][k]));
                }
            }
            if (more.signum() > 0) more = more.min(repeats(model, steps, have));
            if (more.signum() > 0 && before != null && rounds.size() < most / 2) {
                PlannerAmount cap = doublingCap(model, steps, before, have, left, quota);
                if (cap != null) more = more.min(cap);
            }
            if (more.signum() > 0) for (var step : steps) {
                apply(model, step, more, have);
                take(step, more, left, quota);
            }
            rounds.add(new Round(List.copyOf(steps), more.add(1)));
            order.removeIf(p -> left.get(p).signum() == 0);
        }
        return rounds;
    }

    /** A process may occur several times in a lap. */
    private static Step sum(Step a, Step b) {
        var used = new PlannerAmount[a.used.length][];
        for (int s = 0; s < used.length; s++) {
            used[s] = a.used[s].clone();
            for (int k = 0; k < used[s].length; k++) used[s][k] = used[s][k].add(b.used[s][k]);
        }
        return new Step(a.process, a.times.add(b.times), used);
    }

    private static void lack(Model.Process process, PlannerAmount[][] quota, PlannerAmount[] have, Map<Integer, PlannerAmount> lacking) {
        var needs = new HashMap<Integer, PlannerAmount>();
        for (int s = 0; s < quota.length; s++) {
            int most = 0;
            for (int k = 1; k < quota[s].length; k++) if (quota[s][k].compareTo(quota[s][most]) > 0) most = k;
            needs.merge(process.options()[s][most], process.needs()[s], PlannerAmount::add);
        }
        needs.forEach((node, need) -> {
            if (have[node].compareTo(need) < 0) lacking.merge(node, need, PlannerAmount::max);
        });
    }

    private static PlannerAmount least(PlannerAmount a, PlannerAmount b) { return a == null ? b : a.min(b); }

    /**
     * When a lap strictly increases stock of a node that actually limited a step's batch size (while all
     * non-growing inputs already have room to scale up), cap the repetition count to the laps needed to at
     * least double that growing bottleneck so the next round dispatches a larger parallel batch.
     */
    private static PlannerAmount doublingCap(
        Model<?, ?> model,
        List<Step> steps,
        PlannerAmount[] before,
        PlannerAmount[] have,
        Map<Integer, PlannerAmount> left,
        Map<Integer, PlannerAmount[][]> quota
    ) {
        PlannerAmount cap = null;
        for (var step : steps) {
            if (left.get(step.process).signum() <= 0) continue;
            var process = model.processes.get(step.process);
            var rest = quota.get(step.process);
            PlannerAmount nextBatch = step.times.add(1);
            boolean nonGrowingHasRoom = true;
            PlannerAmount stepCap = null;

            for (int s = 0; s < process.needs().length; s++) {
                PlannerAmount neededNext = process.needs()[s].multiply(nextBatch);
                PlannerAmount availBefore = PlannerAmount.ZERO;
                PlannerAmount netGain = PlannerAmount.ZERO;
                PlannerAmount maxQuota = PlannerAmount.ZERO;

                for (int k = 0; k < process.options()[s].length; k++) {
                    int node = process.options()[s][k];
                    // quota already had 1 lap subtracted, so add step.used back to compare against before[]
                    PlannerAmount qBefore = rest[s][k].add(step.used[s][k]);
                    maxQuota = maxQuota.add(qBefore);
                    availBefore = availBefore.add(before[node].min(qBefore));
                    PlannerAmount gain = have[node].subtract(before[node]);
                    if (gain.signum() > 0 && rest[s][k].signum() > 0) {
                        netGain = netGain.add(gain);
                    }
                }

                if (maxQuota.compareTo(neededNext) < 0) {
                    nonGrowingHasRoom = false;
                    break;
                }
                if (netGain.signum() > 0) {
                    if (availBefore.compareTo(neededNext) < 0) {
                        // Laps needed so availBefore + (1 + extra) * netGain >= max(2 * availBefore, neededNext)
                        PlannerAmount targetGain = availBefore.max(neededNext.subtract(availBefore));
                        PlannerAmount totalLaps = targetGain.ceilDiv(netGain);
                        PlannerAmount extra = totalLaps.compareTo(PlannerAmount.ONE) > 0
                            ? totalLaps.subtract(1)
                            : PlannerAmount.ZERO;
                        stepCap = stepCap == null ? extra : stepCap.max(extra);
                    }
                } else if (availBefore.compareTo(neededNext) < 0) {
                    // Limited by a non-growing resource; doubling cannot increase this step's batch size.
                    nonGrowingHasRoom = false;
                    break;
                }
            }

            if (nonGrowingHasRoom && stepCap != null) {
                cap = least(cap, stepCap);
            }
        }
        return cap;
    }

    static Step largest(Model.Process process, int p, PlannerAmount most, PlannerAmount[][] quota, PlannerAmount[] have) {
        for (int s = 0; s < quota.length; s++) {
            var sum = PlannerAmount.ZERO;
            for (int k = 0; k < quota[s].length; k++) sum = sum.add(quota[s][k].min(have[process.options()[s][k]]));
            most = most.min(sum.divide(process.needs()[s]));
        }
        // Inputs may compete for the same node, so this can still be too much.
        for (; most.signum() > 0; most = most.shiftRight(1)) {
            var used = new PlannerAmount[quota.length][];
            var taken = new HashMap<Integer, PlannerAmount>();
            boolean enough = true;
            for (int s = 0; s < quota.length && enough; s++) {
                var need = most.multiply(process.needs()[s]);
                used[s] = new PlannerAmount[quota[s].length];
                for (int k = 0; k < quota[s].length; k++) {
                    int node = process.options()[s][k];
                    var part = need.min(quota[s][k]).min(have[node].subtract(taken.getOrDefault(node, PlannerAmount.ZERO)));
                    used[s][k] = part;
                    need = need.subtract(part);
                    taken.merge(node, part, PlannerAmount::add);
                }
                enough = need.signum() == 0;
            }
            if (enough) return new Step(p, most, used);
        }
        return null;
    }

    static void take(Step step, PlannerAmount laps, Map<Integer, PlannerAmount> left, Map<Integer, PlannerAmount[][]> quota) {
        left.merge(step.process, step.times.multiply(laps).negate(), PlannerAmount::add);
        var rest = quota.get(step.process);
        for (int s = 0; s < rest.length; s++) for (int k = 0; k < rest[s].length; k++) {
            rest[s][k] = rest[s][k].subtract(step.used[s][k].multiply(laps));
        }
    }

    static void apply(Model<?, ?> model, Step step, PlannerAmount laps, PlannerAmount[] have) {
        var process = model.processes.get(step.process);
        for (int s = 0; s < step.used.length; s++) for (int k = 0; k < step.used[s].length; k++) {
            int node = process.options()[s][k];
            have[node] = have[node].subtract(step.used[s][k].multiply(laps));
        }
        for (int o = 0; o < process.outputs().length; o++) {
            int node = process.outputs()[o];
            have[node] = have[node].add(process.yields()[o].multiply(step.times).multiply(laps));
        }
    }

    /** How often the steps can be done with this stock; unlimited counts as a very large number. */
    private static PlannerAmount repeats(Model<?, ?> model, List<Step> steps, PlannerAmount[] have) {
        var change = new HashMap<Integer, PlannerAmount>();
        var lowest = new HashMap<Integer, PlannerAmount>();
        for (var step : steps) {
            var process = model.processes.get(step.process);
            for (int s = 0; s < step.used.length; s++) for (int k = 0; k < step.used[s].length; k++) {
                int node = process.options()[s][k];
                lowest.merge(node, change.merge(node, step.used[s][k].negate(), PlannerAmount::add), PlannerAmount::min);
            }
            for (int o = 0; o < process.outputs().length; o++) {
                change.merge(process.outputs()[o], process.yields()[o].multiply(step.times), PlannerAmount::add);
            }
        }
        PlannerAmount result = null;
        for (var each : lowest.entrySet()) {
            var spare = have[each.getKey()].add(each.getValue());
            if (spare.signum() < 0) return PlannerAmount.ZERO;
            var net = change.get(each.getKey());
            if (net.signum() < 0) result = least(result, spare.divide(net.negate()).add(1));
        }
        return result == null ? PlannerAmount.of(Long.MAX_VALUE) : result;
    }

    /**
     * Executes the rounds from the stock with exact numbers and independently of how they were found. Returns what is
     * there at the end, or null if anything is wrong or the demand is not met.
     */
    static PlannerAmount[] finalStock(Model<?, ?> model, List<Round> rounds) {
        var have = model.stock.clone();
        for (var round : rounds) {
            if (round.times.signum() <= 0) return null;
            var before = have.clone();
            if (!lap(model, round.steps, have)) return null;
            if (round.times.equals(PlannerAmount.ONE)) continue;
            // Each lap changes the stock alike, so if the first and the last one work, so do those in between.
            for (int n = 0; n < have.length; n++) {
                have[n] = before[n].add(have[n].subtract(before[n]).multiply(round.times.subtract(1)));
                if (have[n].signum() < 0) return null;
            }
            if (!lap(model, round.steps, have)) return null;
        }
        for (int n = 0; n < have.length; n++) if (have[n].compareTo(model.demand[n]) < 0) return null;
        return have;
    }

    private static boolean lap(Model<?, ?> model, List<Step> steps, PlannerAmount[] have) {
        for (var step : steps) {
            var process = model.processes.get(step.process);
            if (step.times.signum() <= 0) return false;
            for (int s = 0; s < process.needs().length; s++) {
                var sum = PlannerAmount.ZERO;
                for (int k = 0; k < process.options()[s].length; k++) {
                    var part = step.used[s][k];
                    int node = process.options()[s][k];
                    if (part.signum() < 0) return false;
                    sum = sum.add(part);
                    have[node] = have[node].subtract(part);
                    if (have[node].signum() < 0) return false;
                }
                if (!sum.equals(process.needs()[s].multiply(step.times))) return false;
            }
            for (int o = 0; o < process.outputs().length; o++) {
                int node = process.outputs()[o];
                have[node] = have[node].add(process.yields()[o].multiply(step.times));
            }
        }
        return true;
    }
}
