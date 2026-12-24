package com.y271727uy.computatio.api.dispensatio;

import static org.junit.jupiter.api.Assertions.*;

import com.y271727uy.computatio.api.dispensatio.Solver.Status;
import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DispensatioTest {
    private record Input(int amount, List<Integer> options) {}

    private record Process(int cost, List<Input> inputs, Map<Integer, Integer> outputs) {}

    private record Problem(int[] stock, int[] demand, List<Process> processes) {
        static Problem random(Random random) {
            int nodes = 2 + random.nextInt(4);
            var problem = new Problem(new int[nodes], new int[nodes], new ArrayList<>());
            for (int n = 0; n < nodes; n++) if (random.nextInt(2) == 0) problem.stock[n] = random.nextInt(6);
            for (int d = 1 + random.nextInt(2); d > 0; d--) problem.demand[random.nextInt(nodes)] = 1 + random.nextInt(5);
            for (int p = 1 + random.nextInt(4); p > 0; p--) {
                var inputs = new ArrayList<Input>();
                for (int i = 1 + random.nextInt(2); i > 0; i--) {
                    var options = new LinkedHashSet<>(Set.of(random.nextInt(nodes)));
                    if (random.nextInt(4) == 0) options.add(random.nextInt(nodes));
                    inputs.add(new Input(1 + random.nextInt(3), List.copyOf(options)));
                }
                var outputs = new HashMap<Integer, Integer>();
                for (int o = 1 + random.nextInt(2); o > 0; o--) outputs.put(random.nextInt(nodes), 1 + random.nextInt(3));
                problem.processes.add(new Process(random.nextInt(4), inputs, outputs));
            }
            return problem;
        }

        Dispensatio<Integer, Process> build(Map<Integer, BigInteger> more) {
            var builder = Dispensatio.<Integer, Process>problem();
            for (int n = 0; n < stock.length; n++) {
                builder.stock(n, more.getOrDefault(n, BigInteger.ZERO).add(BigInteger.valueOf(stock[n]))).demand(n, demand[n]);
            }
            for (var process : processes) {
                var each = builder.process(process, process.cost());
                process.inputs().forEach(input -> each.input(input.amount(), input.options()));
                process.outputs().forEach(each::output);
                each.add();
            }
            return builder.build();
        }

        /** The least cost by trying everything, -1 if there is no solution, -2 if there is too much to try. */
        int cheapest() {
            record State(int cost, List<Integer> have) {}
            var queue = new PriorityQueue<>(Comparator.comparingInt(State::cost));
            var done = new HashSet<List<Integer>>();
            boolean cut = false;
            queue.add(new State(0, Arrays.stream(stock).boxed().toList()));
            while (!queue.isEmpty()) {
                var state = queue.poll();
                if (!done.add(state.have)) continue;
                boolean met = true;
                for (int n = 0; n < demand.length; n++) met &= state.have.get(n) >= demand[n];
                if (met) return state.cost;
                if (done.size() > 3000) return -2;
                for (var process : processes) {
                    var after = new HashSet<>(Set.of(state.have));
                    for (var input : process.inputs()) for (int i = 0; i < input.amount(); i++) {
                        var next = new HashSet<List<Integer>>();
                        for (var have : after) for (int option : input.options()) if (have.get(option) > 0) {
                            var less = new ArrayList<>(have);
                            less.set(option, have.get(option) - 1);
                            next.add(less);
                        }
                        after = next;
                    }
                    for (var have : after) {
                        var more = new ArrayList<>(have);
                        process.outputs().forEach((node, amount) -> more.set(node, more.get(node) + amount));
                        if (more.stream().anyMatch(amount -> amount > 40)) cut = true;
                        else queue.add(new State(state.cost + process.cost(), more));
                    }
                }
            }
            return cut ? -2 : -1;
        }

        void check(Plan<Integer, Process> plan, Map<Integer, BigInteger> more) {
            var have = new HashMap<Integer, BigInteger>();
            for (int n = 0; n < stock.length; n++) have.put(n, more.getOrDefault(n, BigInteger.ZERO).add(BigInteger.valueOf(stock[n])));
            var cost = BigInteger.ZERO;
            for (var round : plan.rounds()) for (var lap = BigInteger.ZERO; lap.compareTo(round.times()) < 0; lap = lap.add(BigInteger.ONE)) {
                for (var step : round.steps()) {
                    assertTrue(step.times().signum() > 0);
                    var process = step.process();
                    cost = cost.add(step.times().multiply(BigInteger.valueOf(process.cost())));
                    for (int i = 0; i < process.inputs().size(); i++) {
                        var input = process.inputs().get(i);
                        var used = step.used().get(i);
                        assertTrue(input.options().containsAll(used.keySet()));
                        assertEquals(step.times().multiply(BigInteger.valueOf(input.amount())), used.values().stream().reduce(BigInteger.ZERO, BigInteger::add));
                        used.forEach((node, amount) -> assertTrue(have.merge(node, amount.negate(), BigInteger::add).signum() >= 0));
                    }
                    process.outputs().forEach((node, amount) -> have.merge(node, step.times().multiply(BigInteger.valueOf(amount)), BigInteger::add));
                }
            }
            for (int n = 0; n < demand.length; n++) {
                assertTrue(have.get(n).compareTo(BigInteger.valueOf(demand[n])) >= 0);
                assertEquals(have.get(n), plan.remaining().getOrDefault(n, BigInteger.ZERO));
            }
            assertEquals(cost, plan.cost());
        }
    }

    @Test
    void neverWrongAndRarelyUndecided() {
        var random = new Random(20261224);
        int solvable = 0, unsolvable = 0, missed = 0, unproven = 0, cheapest = 0, shortages = 0, tried = 0;
        for (int sample = 0; sample < 6_000; sample++) {
            var problem = Problem.random(random);
            var solver = problem.build(Map.of()).solver();
            var status = solver.solve();
            int truth = problem.cheapest();
            if (truth >= 0) {
                solvable++;
                assertNotEquals(Status.IMPOSSIBLE, status, problem.toString());
                assertTrue(solver.lowerBound().compareTo(BigInteger.valueOf(truth)) <= 0, problem.toString());
                if (status != Status.SOLVED) missed++;
                else if (solver.plan().cost().intValueExact() == truth) cheapest++;
            } else if (truth == -1) {
                unsolvable++;
                assertNotEquals(Status.SOLVED, status, problem.toString());
                if (status != Status.IMPOSSIBLE) unproven++;
            }
            if (status == Status.SOLVED) {
                problem.check(solver.plan(), Map.of());
                continue;
            }
            tried++;
            var shortage = solver.shortage();
            if (shortage.isEmpty()) continue;
            shortages++;
            assertTrue(!shortage.get().isEmpty() || truth != -1);
            var again = problem.build(shortage.get()).solver();
            if (again.solve() == Status.SOLVED) problem.check(again.plan(), shortage.get());
            else assertNotEquals(Status.IMPOSSIBLE, again.status());
        }
        String counts = "solvable " + solvable + " missed " + missed + " cheapest " + cheapest + " unsolvable " + unsolvable
            + " unproven " + unproven + " shortages " + shortages + "/" + tried;
        System.out.println(counts);
        assertTrue(missed * 50 < solvable, counts);
    }

    @Test
    void plansCanBeTakenBeforeTheEnd() {
        var random = new Random(20261225);
        for (int sample = 0; sample < 3_000; sample++) {
            var problem = Problem.random(random);
            var dispensatio = problem.build(Map.of());
            var solver = dispensatio.solver();
            boolean found = solver.findPlan();
            assertEquals(found, solver.hasPlan());
            if (!found) {
                assertNotEquals(Status.RUNNING, solver.status());
                assertThrows(IllegalStateException.class, solver::plan);
                assertThrows(IllegalStateException.class, solver::cost);
            } else {
                var first = solver.plan();
                var rounds = first.rounds().toString();
                problem.check(first, Map.of());
                assertEquals(Map.of(), solver.shortage().orElseThrow());
                var cost = solver.cost();
                assertEquals(first.cost(), cost);
                while (solver.step()) {
                    assertTrue(solver.cost().compareTo(cost) <= 0);
                    if (solver.cost().compareTo(cost) < 0) problem.check(solver.plan(), Map.of());
                    cost = solver.cost();
                }
                assertEquals(Status.SOLVED, solver.status());
                assertTrue(solver.findPlan());
                problem.check(solver.plan(), Map.of());
                assertEquals(rounds, first.rounds().toString());
            }
            // Stopping in between makes no difference.
            var atOnce = dispensatio.solver();
            assertEquals(atOnce.solve(), solver.status());
            if (found) assertEquals(atOnce.plan(), solver.plan());
        }
    }

    @Test
    void superfluousProcessesChangeNothing() {
        var random = new Random(20261226);
        int solvable = 0, missed = 0, unsolvable = 0, unproven = 0;
        for (int sample = 0; sample < 3_000; sample++) {
            var problem = Problem.random(random);
            int truth = problem.cheapest();
            for (var process : List.copyOf(problem.processes())) for (int copies = random.nextInt(4); copies > 0; copies--) {
                var inputs = new ArrayList<>(process.inputs());
                var outputs = new HashMap<>(process.outputs());
                int cost = process.cost();
                switch (random.nextInt(4)) {
                    // More of the same, dearer, or needed and returned on top.
                    case 0 -> inputs.set(0, new Input(inputs.get(0).amount() + 1 + random.nextInt(2), inputs.get(0).options()));
                    case 1 -> cost += random.nextInt(3);
                    case 2 -> {
                        int output = outputs.keySet().iterator().next();
                        inputs.add(new Input(1, List.of(output)));
                        outputs.merge(output, 1, Integer::sum);
                    }
                    default -> { }
                }
                problem.processes().add(random.nextInt(problem.processes().size() + 1), new Process(cost, inputs, outputs));
            }
            var solver = problem.build(Map.of()).solver();
            var status = solver.solve();
            if (truth >= 0) {
                solvable++;
                assertNotEquals(Status.IMPOSSIBLE, status, problem.toString());
                assertTrue(solver.lowerBound().compareTo(BigInteger.valueOf(truth)) <= 0, problem.toString());
                if (status != Status.SOLVED) missed++;
                else assertTrue(solver.cost().compareTo(BigInteger.valueOf(truth)) >= 0, problem.toString());
            } else if (truth == -1) {
                unsolvable++;
                assertNotEquals(Status.SOLVED, status, problem.toString());
                if (status != Status.IMPOSSIBLE) unproven++;
            }
            if (status == Status.SOLVED) problem.check(solver.plan(), Map.of());
        }
        String counts = "with copies: solvable " + solvable + " missed " + missed + " unsolvable " + unsolvable + " unproven " + unproven;
        System.out.println(counts);
        assertTrue(missed * 50 < solvable, counts);
    }

    @Test
    void returnedOrYieldedAnewIsTheSame() {
        for (boolean both : new boolean[]{false, true}) {
            var builder = templates(1).stock("ingot", 1000).demand("tool", 1000);
            // Needs a template, gives it back, and makes one more: the same as making two out of one.
            if (both) builder.process("copy again", 1).input(1, "template").input(7, "diamond").input(1, "rack").output("template", 2).add()
                // A larger seed for the same gain.
                .process("copy two", 1).input(2, "template").input(7, "diamond").input(1, "rack").output("template", 3).add();
            var solver = builder.build().solver();
            assertEquals(Status.SOLVED, solver.solve());
            assertEquals(BigInteger.valueOf(1999), solver.cost());
        }
    }

    @Test
    void hugeChoicesAreNotTriedOneByOne() {
        // The key is lent out but never there. Before that shows, trying mixtures of a and b must not take forever.
        var builder = Dispensatio.<String, String>problem().stock("a", 1L << 39).stock("b", 5).stock("c", 1).demand("goal", 2)
            .process("mix", 1).input(1L << 39, "a", "b").output("half", 1).add()
            .process("join", 1).input(1, "half").input(1, "key").output("goal", 1).output("key", 1).add()
            .process("forge", 1).input(1, "goal").input(1, "c").output("key", 1).add()
            .process("odd", 1).input(3, "c").output("key", 1).add()
            .process("more", 1).input(1, "half").input(1, "c", "b").output("c", 1).add();
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertNotEquals(Status.SOLVED, builder.build().solver().solve()));
    }

    @Test
    void smallAndHugeAmountsMix() {
        long huge = 1L << 38;
        for (int seed = 0; seed < 2_000; seed++) {
            var random = new Random(seed);
            int nodes = 4 + random.nextInt(4);
            var builder = Dispensatio.<Integer, Integer>problem().demand(random.nextInt(nodes), 2 * huge + 1 + random.nextInt(3));
            for (int n = 0; n < nodes; n++) builder.stock(n, random.nextInt(3) == 0 ? 2 * huge : random.nextInt(3));
            for (int p = 2 + random.nextInt(5); p > 0; p--) {
                var each = builder.process(p, 1);
                for (int i = 1 + random.nextInt(2); i > 0; i--) {
                    var options = new LinkedHashSet<Integer>();
                    for (int k = 1 + random.nextInt(3); k > 0; k--) options.add(random.nextInt(nodes));
                    each.input(random.nextInt(2) == 0 ? huge : 1 + random.nextInt(3), options);
                }
                each.output(random.nextInt(nodes), random.nextInt(3) == 0 ? huge : 1 + random.nextInt(3)).add();
            }
            var solver = builder.build().solver();
            if (solver.solve() == Status.SOLVED) assertTrue(solver.lowerBound().compareTo(solver.cost()) <= 0);
        }
    }

    @Test
    void longCompressionChainsAreStillProven() {
        // One at the end is worth 9^20 at the beginning, so weights differ by more than a double has digits.
        var builder = Dispensatio.<String, String>problem().stock("c0", 70_000_000_000L).demand("part", 5_000_000_000L)
            .process("press", 1).input(1, "c20").output("part", 1).add()
            .process("forge", 1).input(1, "iron").output("part", 1).add();
        for (int i = 1; i <= 20; i++) builder.process("c" + i, 1).input(9, "c" + (i - 1)).output("c" + i, 1).add();
        var solver = builder.build().solver();
        assertEquals(Status.IMPOSSIBLE, solver.solve());
        var weights = solver.impossibility().weights();
        assertTrue(weights.get("part").compareTo(weights.get("c0").multiply(BigInteger.valueOf(9).pow(20))) <= 0);
        assertTrue(weights.get("part").multiply(BigInteger.valueOf(5_000_000_000L)).compareTo(weights.get("c0").multiply(BigInteger.valueOf(70_000_000_000L))) > 0);
        solver = builder.stock("iron", 5_000_000_000L).build().solver();
        assertEquals(Status.SOLVED, solver.solve());
    }

    @Test
    void thereIsNoHalfMold() {
        // A ten thousandth of a mold would do, but even that takes a whole one.
        long giga = 1_000_000_000L;
        var builder = Dispensatio.<String, String>problem().stock("clay", 1).stock("iron", 6 * giga + 2).stock("tin", 6 * giga).demand("goal", 5 * giga)
            .process("goal", 1).input(2, "plate", "sheet").input(1, "mold").output("goal", 1).add()
            .process("mold", 1).input(1, "clay").input(3, "iron").output("mold", 1L << 44).add()
            .process("plate", 1).input(1, "iron").input(1, "mold").output("plate", 1).add()
            .process("sheet", 1).input(3, "tin").input(1, "mold").output("sheet", 2).add();
        assertEquals(Status.IMPOSSIBLE, builder.build().solver().solve());
        assertEquals(Status.SOLVED, builder.stock("iron", 6 * giga + 3).build().solver().solve());
    }

    @Test
    void tightSmallOrdersWorkOut() {
        var builder = Dispensatio.<String, String>problem().stock("ore", 126).stock("rod", 42).demand("goal", 14)
            .process("goal", 1).input(3, "part").output("goal", 1).add()
            .process("part", 1).input(3, "wire", "rod").input(1, "rod").output("part", 1).add()
            .process("rods", 1).input(3, "ore").output("rod", 2).add()
            .process("rod", 1).input(4, "ore").output("rod", 1).add()
            .process("wire", 1).input(1, "ore").output("wire", 1).add();
        var solver = builder.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        assertEquals(BigInteger.valueOf(14 + 42 + 126), solver.cost());
        assertNotEquals(Status.SOLVED, builder.stock("ore", 125).build().solver().solve());
    }

    @Test
    void quickTakesProcessesInOrder() {
        var problem = Dispensatio.<String, String>problem().stock("ore", 100).stock("gem", 2).demand("goal", 3)
            .process("dear", 9).input(2, "ore").output("goal", 1).add()
            .process("cheap", 1).input(1, "ore").output("goal", 1).add().build();
        var solver = problem.solver(Strategy.QUICK);
        assertEquals(Status.SOLVED, solver.solve());
        assertEquals(BigInteger.valueOf(27), solver.cost());
        assertEquals(BigInteger.valueOf(3), solve(problem));
        // What runs out is made, and what cannot be made that way is left to the usual search.
        var mixed = Dispensatio.<String, String>problem().stock("ore", 10).stock("gem", 2).demand("goal", 3)
            .process("goal", 1).input(1, "gem").output("goal", 1).add()
            .process("gem", 1).input(1, "coal").output("gem", 1).add()
            .process("other", 1).input(5, "ore").output("goal", 1).add().build();
        assertEquals(Status.SOLVED, mixed.solver(Strategy.QUICK).solve());
        var copies = Dispensatio.<String, String>problem().stock("template", 1).stock("gem", 63).demand("tool", 10)
            .process("tool", 1).input(1, "template").output("tool", 1).add()
            .process("copy", 1).input(1, "template").input(7, "gem").output("template", 2).add().build();
        assertEquals(Status.SOLVED, copies.solver(Strategy.QUICK).solve());
    }

    private static BigInteger solve(Dispensatio<String, String> problem) {
        var solver = problem.solver();
        assertEquals(Status.SOLVED, solver.solve());
        return solver.cost();
    }

    @Test
    void manyChoicesStayWithinMemory() {
        var random = new Random(5);
        for (int sample = 0; sample < 3; sample++) {
            var builder = Dispensatio.<Integer, Integer>problem().demand(50, 3);
            for (int n = 0; n < 24; n++) builder.stock(n, 40);
            for (int p = 0; p < 60; p++) {
                var each = builder.process(p, 1 + random.nextInt(3));
                for (int i = 0; i < 3; i++) {
                    var options = new LinkedHashSet<Integer>();
                    for (int k = 0; k < 16; k++) options.add(random.nextInt(24));
                    each.input(4, options);
                }
                each.output(24 + random.nextInt(24), 1).add();
            }
            // Needs one of itself, so the search has to look at everything else in vain.
            builder.process(-1, 1).input(1, 50).input(1, 24).output(50, 2).add();
            builder.process(-2, 1).input(1, 49).output(50, 1).add().process(-3, 1).input(2, 50).output(49, 1).add();
            assertNotEquals(Status.SOLVED, builder.build().solver().solve());
        }
    }

    @Test
    void aCheaperPlanFollowsTheFirst() {
        // One at a time, each is cheaper alone. Together they are cheaper from the third process.
        var solver = Dispensatio.<String, String>problem().stock("ore", 1000).demand("iron", 10).demand("slag", 10)
            .process("iron", 3).input(1, "ore").output("iron", 1).add()
            .process("slag", 3).input(1, "ore").output("slag", 1).add()
            .process("both", 4).input(1, "ore").output("iron", 1).output("slag", 1).add()
            .build().solver();
        assertTrue(solver.findPlan());
        assertEquals(Status.RUNNING, solver.status());
        var first = solver.plan();
        assertEquals(BigInteger.valueOf(60), first.cost());
        assertEquals(Status.SOLVED, solver.solve());
        assertEquals(BigInteger.valueOf(40), solver.cost());
        assertEquals(solver.cost(), solver.lowerBound());
        assertEquals(BigInteger.valueOf(60), first.cost());
    }

    private static Dispensatio.Builder<String, String> templates(long stock) {
        return Dispensatio.<String, String>problem().stock("template", stock).stock("diamond", 1_000_000).stock("rack", 1_000_000)
            .process("copy", 1).input(1, "template").input(7, "diamond").input(1, "rack").output("template", 2).add()
            .process("upgrade", 1).input(1, "template").input(1, "ingot").output("tool", 1).add();
    }

    @Test
    void oneTemplateBecomesAThousand() {
        var solver = templates(1).demand("template", 1000).build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        assertEquals(BigInteger.valueOf(999), solver.plan().cost());
        assertEquals(BigInteger.valueOf(999), solver.lowerBound());
        assertTrue(solver.plan().rounds().size() < 20);

        var tools = templates(1).stock("ingot", 1000).demand("tool", 1000).build().solver();
        assertEquals(Status.SOLVED, tools.solve());
        assertEquals(BigInteger.valueOf(1999), tools.plan().cost());
    }

    @Test
    void onlyTheFirstTemplateIsMissing() {
        var solver = templates(0).demand("tool", 1000).stock("ingot", 400).build().solver();
        assertEquals(Status.IMPOSSIBLE, solver.solve());
        assertEquals(List.of("tool"), solver.impossibility().unreachable());
        assertEquals(Map.of("template", BigInteger.ONE, "ingot", BigInteger.valueOf(600)), solver.shortage().orElseThrow());
        assertThrows(IllegalStateException.class, solver::plan);
    }

    @Test
    void oneBucketGoesAround() {
        var solver = Dispensatio.<String, String>problem().stock("bucket", 1).stock("flour", 5000).demand("dough", 5000)
            .process("fill", 1).input(1, "bucket").output("water", 1).add()
            .process("knead", 1).input(1, "water").input(1, "flour").output("dough", 1).output("bucket", 1).add()
            .build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        var rounds = solver.plan().rounds();
        assertTrue(rounds.size() <= 3);
        assertTrue(rounds.stream().anyMatch(round -> round.times().intValueExact() >= 4999));
    }

    @Test
    void whatIsReturnedHasToBeMadeFirst() {
        // Neither the press nor the bucket is used up, and there is none of either.
        var solver = Dispensatio.<String, String>problem().stock("iron", 5000).stock("water source", 5000).demand("cake", 1000)
            .process("make press", 1).input(4, "iron").output("press", 1).add()
            .process("plate", 1).input(1, "press").input(1, "iron").output("press", 1).output("plate", 1).add()
            .process("make bucket", 1).input(3, "plate").output("bucket", 1).add()
            .process("fill", 1).input(1, "bucket").input(1, "water source").output("water", 1).add()
            .process("bake", 1).input(2, "water").input(1, "plate").output("cake", 1).output("bucket", 2).add()
            .build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        // One press, two buckets with three plates each.
        assertEquals(BigInteger.valueOf(1 + 6 + 2 + 1000 + 2000 + 1000), solver.plan().cost());
    }

    @Test
    void twoBucketsAtOnceCannotComeFromOne() {
        // The amounts balance, but the only bucket is never full twice at the same time.
        var builder = Dispensatio.<String, String>problem().stock("bucket", 1).stock("water source", 1_000_000).stock("flour", 1_000_000)
            .process("fill", 1).input(1, "bucket").input(1, "water source").output("water", 1).add()
            .process("bake", 1).input(2, "water").input(1, "flour").output("cake", 1).output("bucket", 2).add()
            .demand("cake", 1000);
        var solver = builder.build().solver();
        assertEquals(Status.IMPOSSIBLE, solver.solve());
        assertEquals(List.of("cake"), solver.impossibility().unreachable());
        solver = builder.stock("bucket", 2).build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        assertEquals(BigInteger.valueOf(3000), solver.plan().cost());
    }

    @Test
    void theSeedMayBeUsedUpAtTheEnd() {
        // The only gear drives the mill until the last step takes it.
        var solver = Dispensatio.<String, String>problem().stock("ore", 1000).demand("clock", 1)
            .process("cast", 1).input(1, "ore").output("gear", 1).add()
            .process("mill", 1).input(1, "gear").input(1, "ore").output("gear", 1).output("dust", 1).add()
            .process("assemble", 1).input(1, "gear").input(900, "dust").output("clock", 1).add()
            .build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        assertEquals(BigInteger.valueOf(902), solver.plan().cost());
    }

    @Test
    void theOnlyBucketIsNotFilledTooEarly() {
        // Filling it with milk first would leave none for the water that the dough takes before.
        var solver = Dispensatio.<String, String>problem().stock("bucket", 1).stock("cow", 10_000).stock("well", 10_000).demand("cake", 500)
            .process("milk", 1).input(1, "bucket").input(1, "cow").output("milk", 1).add()
            .process("water", 1).input(1, "bucket").input(1, "well").output("water", 1).add()
            .process("dough", 1).input(1, "water").output("dough", 1).output("bucket", 1).add()
            .process("cake", 1).input(1, "dough").input(1, "milk").output("cake", 1).output("bucket", 1).add()
            .build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        assertEquals(BigInteger.valueOf(2000), solver.plan().cost());
    }

    @Test
    void mixesOptionsAndRoutesAndExplainsWhyNot() {
        var builder = Dispensatio.<String, String>problem().stock("oak", 5).stock("birch", 4)
            .process("table", 1).input(3, "oak", "birch").output("table", 1).add();
        var solver = builder.demand("table", 3).build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        solver = builder.demand("table", 4).build().solver();
        assertEquals(Status.IMPOSSIBLE, solver.solve());
        assertEquals(Map.of("oak", BigInteger.ONE, "birch", BigInteger.ONE, "table", BigInteger.valueOf(3)), solver.impossibility().weights());
        var shortage = solver.shortage().orElseThrow();
        assertEquals(BigInteger.valueOf(3), shortage.values().stream().reduce(BigInteger.ZERO, BigInteger::add));
    }

    @Test
    void amountsAreExactBeyondLong() {
        var huge = BigInteger.TEN.pow(40).add(BigInteger.ONE);
        var solver = Dispensatio.<String, String>problem().stock("log", huge).demand("plank", huge.multiply(BigInteger.valueOf(4)))
            .process("saw", 1).input(1, "log").output("plank", 4).add().build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        assertEquals(huge, solver.plan().cost());
        solver = Dispensatio.<String, String>problem().stock("log", huge).demand("plank", huge.multiply(BigInteger.valueOf(4)).add(BigInteger.ONE))
            .process("saw", 1).input(1, "log").output("plank", 4).add().build().solver();
        assertNotEquals(Status.SOLVED, solver.solve());
    }

    @Test
    void nothingToDoAndNoBudget() {
        var solver = Dispensatio.<String, String>problem().stock("a", 3).demand("a", 2).build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        assertEquals(List.of(), solver.plan().rounds());
        assertEquals(Map.of("a", BigInteger.valueOf(3)), solver.plan().remaining());
        assertEquals(Status.UNDECIDED, templates(1).demand("template", 5).build().solver(new Limits(0, 0)).solve());
        assertThrows(IllegalArgumentException.class, () -> Dispensatio.<String, String>problem().stock("a", -1));
        assertThrows(IllegalArgumentException.class, () -> Dispensatio.<String, String>problem().process("p", 0).input(0, "a"));
    }

    /** Problems from the same builder share what has not changed, but must not notice what happens to it later. */
    @Test
    void buildersCanBeReused() {
        var builder = Dispensatio.<String, String>problem().stock("ore", 4).demand("ingot", 4);
        builder.process("smelt", 1).input(1, "ore").output("ingot", 1).add();
        var first = builder.build();
        var more = builder.demand("ingot", 5).build();
        var stocked = builder.stock("ore", 9).build();
        var newNode = builder.stock("scrap", 7).build();
        builder.process("recycle", 0).input(1, "scrap").output("ore", 1).output("ingot", 1).output("ore", 1).add();
        var newProcess = builder.stock("ore", 0).build();
        for (int round = 0; round < 2; round++) {
            assertEquals(Solver.Status.SOLVED, first.solver().solve());
            assertEquals(Solver.Status.IMPOSSIBLE, more.solver().solve());
            assertEquals(Solver.Status.SOLVED, stocked.solver().solve());
            assertEquals(Solver.Status.SOLVED, newNode.solver().solve());
            var last = newProcess.solver();
            assertEquals(Solver.Status.SOLVED, last.solve());
            assertEquals(java.math.BigInteger.ZERO, last.cost());
        }
        assertThrows(IllegalArgumentException.class, () -> builder.process("bad", 1).input(0, "ore"));
        assertThrows(IllegalArgumentException.class, () -> builder.process("bad", 1).input(1, java.util.List.of()));
    }

    /** Several processes can be put together at once, but none can be changed once it was added. */
    @Test
    void processesDoNotGetMixedUp() {
        var builder = Dispensatio.<String, String>problem().stock("ore", 4).stock("coal", 4).demand("ingot", 4);
        var slow = builder.process("slow", 1).input(1, "ore");
        var fast = builder.process("fast", 1).input(1, "ore").input(1, "coal").output("ingot", 1).output("ingot", 1);
        slow.output("ingot", 1).add();
        var before = builder.build();
        fast.add();
        var after = builder.build();
        assertThrows(IllegalStateException.class, () -> slow.output("ingot", 5));
        assertThrows(IllegalStateException.class, () -> slow.input(1, "coal"));
        assertThrows(IllegalStateException.class, slow::add);
        assertEquals(BigInteger.valueOf(4), solved(before).cost());
        assertEquals(BigInteger.valueOf(2), solved(after).cost());
        assertEquals(BigInteger.valueOf(4), solved(before).cost());
    }

    /** Beyond the range of doubles there may be no answer, but never a wrong one or an exception. */
    @Test
    void amountsMayExceedDoubles() {
        for (int digits : new int[]{300, 308, 309, 320, 1000}) for (var strategy : Strategy.values()) {
            var much = BigInteger.TEN.pow(digits);
            for (int less = 0; less < 2; less++) {
                var builder = Dispensatio.<String, String>problem().stock("a", much.subtract(BigInteger.valueOf(less))).demand("c", much);
                builder.process("once", 1).input(much, List.of("a")).output("b", much).add();
                builder.process("each", 1).input(1, "b").output("c", 1).add();
                builder.process("double", 1).input(much, List.of("b")).input(1, "d").output("c", much.shiftLeft(1)).add();
                var solver = builder.build().solver(strategy);
                assertNotEquals(less == 0 ? Status.IMPOSSIBLE : Status.SOLVED, solver.solve());
                solver.shortage();
            }
        }
    }

    private static Solver<String, String> solved(Dispensatio<String, String> problem) {
        var solver = problem.solver();
        assertEquals(Status.SOLVED, solver.solve());
        return solver;
    }
}
