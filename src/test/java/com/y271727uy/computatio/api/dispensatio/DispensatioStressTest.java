package com.y271727uy.computatio.api.dispensatio;

import com.y271727uy.computatio.api.dispensatio.Solver.Status;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Problems of unrelated kinds whose answer is known from how they were made: either something was executed at random
 * and what came of it is demanded, or every process keeps the total weight and more than that is demanded.
 */
class DispensatioStressTest {
    private static final BigInteger ZERO = BigInteger.ZERO, ONE = BigInteger.ONE;
    private static final BigInteger[] SCALES = {BigInteger.valueOf(6), BigInteger.valueOf(1000), BigInteger.TEN.pow(9), BigInteger.TEN.pow(30)};

    private record Input(long amount, List<Integer> options) {}

    private record Process(List<Input> inputs, Map<Integer, Long> outputs, long cost) {}

    private static Input input(long amount, Integer... options) { return new Input(amount, List.of(options)); }

    /** What there is a lot of, and what there is only one or two of. */
    private static final class Problem {
        final Random random;
        final List<Process> processes = new ArrayList<>();
        final List<Integer> plenty = new ArrayList<>(), scarce = new ArrayList<>();
        int nodes;
        BigInteger[] stock, demand;

        Problem(long seed) { random = new Random(seed); }

        int node() { return nodes++; }

        int plenty() {
            plenty.add(nodes);
            return nodes++;
        }

        int scarce() {
            scarce.add(nodes);
            return nodes++;
        }

        int upTo(int most) { return 1 + random.nextInt(most); }

        void add(long cost, Map<Integer, Long> outputs, Input... inputs) { processes.add(new Process(List.of(inputs), outputs, cost)); }

        BigInteger amount(BigInteger most) { return new BigInteger(most.bitLength() + 8, random).mod(most).add(ONE); }

        Solver<Integer, Process> solver(Strategy strategy) {
            var builder = Dispensatio.<Integer, Process>problem();
            for (int n = 0; n < nodes; n++) {
                builder.stock(n, stock[n]);
                if (demand[n].signum() > 0) builder.demand(n, demand[n]);
            }
            for (var process : processes) {
                var each = builder.process(process, process.cost);
                for (var input : process.inputs) each.input(input.amount, input.options);
                process.outputs.forEach(each::output);
                each.add();
            }
            return builder.build().solver(strategy);
        }

        /** Executes at random, then demands some of what there is more of. False if nothing is. */
        boolean demandWhatCanBeDone(BigInteger scale) {
            stock = new BigInteger[nodes];
            demand = new BigInteger[nodes];
            Arrays.fill(stock, ZERO);
            Arrays.fill(demand, ZERO);
            for (int n : plenty) stock[n] = scale.add(amount(scale));
            for (int n : scarce) stock[n] = BigInteger.valueOf(upTo(2));
            var have = stock.clone();
            for (int i = 30 + random.nextInt(60) + processes.size() / 2; i > 0; i--) {
                var process = processes.get(random.nextInt(processes.size()));
                var needs = new HashMap<Integer, Long>();
                for (var input : process.inputs) needs.merge(input.options.get(random.nextInt(input.options.size())), input.amount, Long::sum);
                var most = needs.entrySet().stream().map(need -> have[need.getKey()].divide(BigInteger.valueOf(need.getValue()))).reduce(BigInteger::min).orElseThrow();
                if (most.signum() == 0) continue;
                var times = random.nextInt(3) == 0 ? most : amount(most);
                needs.forEach((n, each) -> have[n] = have[n].subtract(times.multiply(BigInteger.valueOf(each))));
                process.outputs.forEach((n, each) -> have[n] = have[n].add(times.multiply(BigInteger.valueOf(each))));
            }
            int left = upTo(3);
            for (int n = nodes - 1; n >= 0 && left > 0; n--) if (have[n].compareTo(stock[n]) > 0 && random.nextInt(3) > 0) {
                demand[n] = have[n];
                left--;
            }
            return left < 3 && Arrays.stream(demand).anyMatch(each -> each.signum() > 0);
        }
    }

    private enum Kind {
        /** Vehicles which come back or stay where they went. */
        TRANSPORT {
            void fill(Problem p) {
                int places = 3 + p.random.nextInt(5);
                int fuel = p.plenty(), power = p.plenty();
                int[] goods = new int[places], trucks = new int[places];
                for (int i = 0; i < places; i++) {
                    goods[i] = i == 0 ? p.plenty() : p.node();
                    trucks[i] = i == 0 ? p.scarce() : p.node();
                }
                for (int from = 0; from < places; from++) for (int to : new int[]{(from + 1) % places, p.random.nextInt(places)}) {
                    if (from == to) continue;
                    long way = p.upTo(5), load = p.upTo(8);
                    p.add(way, Map.of(trucks[to], 1L), input(1, trucks[from]), input(way, fuel, power));
                    p.add(way, Map.of(trucks[to], 1L, goods[to], load), input(1, trucks[from]), input(way, fuel, power), input(load, goods[from]));
                }
            }
        },
        /** Tools that are held for a while by one job at a time. */
        LOCKS {
            void fill(Problem p) {
                int before = p.plenty(), first = p.scarce(), second = p.scarce();
                for (int i = 3 + p.random.nextInt(8); i > 0; i--) {
                    int running = p.node(), done = p.node();
                    p.add(1, Map.of(running, 1L), input(1, first), input(1, second), input(p.upTo(3), before));
                    p.add(p.upTo(3), Map.of(first, 1L, second, 1L, done, (long) p.upTo(3)), input(1, running));
                    before = done;
                }
            }
        },
        /** Long ways with a few shorter ones. */
        CHAIN {
            void fill(Problem p) {
                int before = p.plenty(), other = p.plenty();
                for (int i = 20 + p.random.nextInt(100); i > 0; i--) {
                    int next = p.node();
                    p.add(p.upTo(3), Map.of(next, p.random.nextInt(12) == 0 ? 2L : 1L), input(1, before));
                    if (p.random.nextInt(6) == 0) p.add(5, Map.of(next, 3L), input(2, before), input(1, other));
                    before = next;
                }
            }
        },
        /** Many things that can stand in for each other. */
        CHOICE {
            void fill(Problem p) {
                int nodes = 10 + p.random.nextInt(30);
                for (int n = 0; n < nodes; n++) if (n < nodes / 2) p.plenty(); else p.node();
                for (int i = 2 * nodes; i > 0; i--) {
                    int output = nodes / 3 + p.random.nextInt(nodes - nodes / 3);
                    var inputs = new ArrayList<Input>();
                    for (int s = p.upTo(3); s > 0; s--) {
                        var options = new LinkedHashSet<Integer>();
                        for (int k = p.upTo(16); k > 0; k--) options.add(p.random.nextInt(output));
                        inputs.add(new Input(p.upTo(5), List.copyOf(options)));
                    }
                    p.processes.add(new Process(inputs, Map.of(output, (long) p.upTo(4)), p.upTo(6)));
                }
            }
        },
        /** Things that multiply once there is a first one. */
        GROWTH {
            void fill(Problem p) {
                int feed = p.plenty(), before = -1;
                for (int i = p.upTo(6); i > 0; i--) {
                    int breed = before < 0 ? p.scarce() : p.node(), fruit = p.node();
                    if (before >= 0) p.add(2, Map.of(breed, 1L), input(1 + p.upTo(5), before));
                    p.add(1, Map.of(breed, 2L), input(1, breed), input(p.upTo(4), feed));
                    p.add(1, Map.of(fruit, (long) p.upTo(3)), input(1, breed));
                    before = fruit;
                }
            }
        },
        /** Exact sums of uneven parts. */
        COINS {
            void fill(Problem p) {
                int sum = p.node();
                for (int i = 2 + p.upTo(12); i > 0; i--) p.add(p.random.nextInt(3), Map.of(sum, (long) p.upTo(60)), input(1, p.random.nextInt(3) == 0 ? p.scarce() : p.plenty()));
                p.add(1, Map.of(p.node(), 1L), input(6 + p.upTo(90), sum));
            }
        },
        /** One thing that goes through states and leaves something behind in some of them. */
        RING {
            void fill(Problem p) {
                int feed = p.plenty(), first = p.scarce(), state = first;
                for (int i = 2 + p.upTo(20); i >= 0; i--) {
                    int next = i == 0 ? first : p.node();
                    var outputs = new HashMap<>(Map.of(next, 1L));
                    if (i == 0 || p.random.nextInt(3) == 0) outputs.put(p.node(), (long) p.upTo(3));
                    p.add(1, outputs, input(1, state), input(p.upTo(2), feed));
                    state = next;
                }
            }
        };

        abstract void fill(Problem p);
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    void whatWasDoneIsNeverCalledImpossible(Kind kind) {
        int all = 0, solved = 0;
        for (int seed = 0; seed < 160; seed++) {
            var problem = new Problem(seed);
            kind.fill(problem);
            if (!problem.demandWhatCanBeDone(SCALES[seed % SCALES.length])) continue;
            all++;
            var quick = problem.solver(Strategy.QUICK);
            assertNotEquals(Status.IMPOSSIBLE, quick.solve(), kind + " " + seed);
            if (quick.hasPlan()) check(problem, quick.plan(), "quick " + kind + " " + seed);
            var solver = problem.solver(Strategy.CHEAP);
            var status = solver.solve();
            assertTrue(quick.hasPlan() || status != Status.SOLVED, "quick " + kind + " " + seed);
            assertNotEquals(Status.IMPOSSIBLE, status, kind + " " + seed);
            if (status != Status.SOLVED) continue;
            solved++;
            assertTrue(solver.lowerBound().compareTo(solver.cost()) <= 0);
            check(problem, solver.plan(), kind + " " + seed);
        }
        System.out.println("stress " + kind + " solved " + solved + " of " + all);
        assertTrue(all >= 60 && solved >= 0.9 * all, kind + " solved " + solved + " of " + all);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3})
    void moreThanEverythingWeighsIsProvenImpossible(int scale) {
        int undecided = 0;
        for (int seed = 0; seed < 16; seed++) {
            var problem = new Problem(seed);
            var random = problem.random;
            int nodes = problem.nodes = 4 + random.nextInt(24);
            int[] weight = random.ints(nodes, 1, 8).toArray();
            for (int i = 4 * nodes; i > 0; i--) {
                int left = 0;
                var inputs = new ArrayList<Input>();
                for (int s = problem.upTo(3); s > 0; s--) {
                    int a = random.nextInt(nodes), b = random.nextInt(nodes), amount = problem.upTo(4);
                    if (random.nextInt(4) > 0) b = a;
                    inputs.add(a == b ? input(amount, a) : input(amount, a, b));
                    left += amount * Math.min(weight[a], weight[b]);
                }
                var outputs = new HashMap<Integer, Long>();
                for (int k = 0; k < 14; k++) {
                    int output = random.nextInt(nodes);
                    if (weight[output] > left || outputs.size() == 3 && !outputs.containsKey(output)) continue;
                    outputs.merge(output, 1L, Long::sum);
                    left -= weight[output];
                }
                if (!outputs.isEmpty()) problem.processes.add(new Process(inputs, outputs, random.nextInt(4)));
            }
            problem.stock = new BigInteger[nodes];
            problem.demand = new BigInteger[nodes];
            Arrays.fill(problem.demand, ZERO);
            var total = ZERO;
            for (int n = 0; n < nodes; n++) {
                problem.stock[n] = random.nextInt(3) == 0 ? problem.amount(SCALES[scale]) : ZERO;
                total = total.add(problem.stock[n].multiply(BigInteger.valueOf(weight[n])));
            }
            // Often just one too many.
            int wanted = random.nextInt(nodes);
            problem.demand[wanted] = total.divide(BigInteger.valueOf(weight[wanted])).add(random.nextBoolean() ? ONE : problem.amount(SCALES[scale]));

            assertNotEquals(Status.SOLVED, problem.solver(Strategy.QUICK).solve());
            var solver = problem.solver(Strategy.CHEAP);
            var status = solver.solve();
            assertNotEquals(Status.SOLVED, status);
            if (status == Status.IMPOSSIBLE) checkProof(problem, solver.impossibility());
            else undecided++;
        }
        assertTrue(undecided <= 1, undecided + " undecided");
    }

    /** Executes the plan step by step. */
    private static void check(Problem problem, Plan<Integer, Process> plan, String name) {
        var have = problem.stock.clone();
        for (var round : plan.rounds()) {
            var before = have.clone();
            execute(round.steps(), have, name);
            var more = round.times().subtract(ONE);
            if (more.signum() == 0) continue;
            // All laps change the same, so if the last one works, those between do too.
            for (int n = 0; n < have.length; n++) have[n] = before[n].add(have[n].subtract(before[n]).multiply(more));
            execute(round.steps(), have, name);
        }
        for (int n = 0; n < have.length; n++) assertTrue(have[n].compareTo(problem.demand[n]) >= 0, name);
    }

    private static void execute(List<Plan.Step<Integer, Process>> steps, BigInteger[] have, String name) {
        for (var step : steps) {
            var inputs = step.process().inputs;
            for (int s = 0; s < inputs.size(); s++) {
                var sum = ZERO;
                for (var used : step.used().get(s).entrySet()) {
                    assertTrue(inputs.get(s).options.contains(used.getKey()) && used.getValue().signum() >= 0, name);
                    have[used.getKey()] = have[used.getKey()].subtract(used.getValue());
                    assertTrue(have[used.getKey()].signum() >= 0, name);
                    sum = sum.add(used.getValue());
                }
                assertEquals(step.times().multiply(BigInteger.valueOf(inputs.get(s).amount)), sum, name);
            }
            step.process().outputs.forEach((n, each) -> have[n] = have[n].add(step.times().multiply(BigInteger.valueOf(each))));
        }
    }

    /** No process whose inputs can all be had may gain weight, and the demand has to weigh more than the stock. */
    private static void checkProof(Problem problem, Impossibility<Integer> proof) {
        var had = new LinkedHashSet<Integer>();
        for (int n = 0; n < problem.nodes; n++) if (problem.stock[n].signum() > 0) had.add(n);
        for (int before = -1; before != had.size(); ) {
            before = had.size();
            for (var process : problem.processes) if (process.inputs.stream().allMatch(input -> input.options.stream().anyMatch(had::contains))) had.addAll(process.outputs.keySet());
        }
        if (!proof.unreachable().isEmpty()) {
            for (int n : proof.unreachable()) assertFalse(had.contains(n));
            return;
        }
        var weights = proof.weights();
        // Small problems can also be settled by trying everything.
        if (weights.isEmpty()) return;
        for (var weight : weights.values()) assertTrue(weight.signum() >= 0);
        for (var process : problem.processes) {
            if (!process.inputs.stream().allMatch(input -> input.options.stream().anyMatch(had::contains))) continue;
            var gained = ZERO;
            for (var output : process.outputs.entrySet()) gained = gained.add(weights.getOrDefault(output.getKey(), ZERO).multiply(BigInteger.valueOf(output.getValue())));
            for (var input : process.inputs) {
                var least = input.options.stream().filter(had::contains).map(n -> weights.getOrDefault(n, ZERO)).reduce(BigInteger::min).orElseThrow();
                gained = gained.subtract(least.multiply(BigInteger.valueOf(input.amount)));
            }
            assertTrue(gained.signum() <= 0);
        }
        var missing = ZERO;
        for (int n = 0; n < problem.nodes; n++) missing = missing.add(weights.getOrDefault(n, ZERO).multiply(problem.demand[n].subtract(problem.stock[n])));
        assertTrue(missing.signum() > 0);
    }
}
