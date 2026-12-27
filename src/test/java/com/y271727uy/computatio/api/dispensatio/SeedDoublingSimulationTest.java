package com.y271727uy.computatio.api.dispensatio;

import static org.junit.jupiter.api.Assertions.*;

import com.y271727uy.computatio.api.dispensatio.Plan.Round;
import com.y271727uy.computatio.api.dispensatio.Plan.Step;
import com.y271727uy.computatio.api.dispensatio.Solver.Status;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Simulation and verification tests for exponential seed-doubling / catalyst-amplification crafting scenarios.
 */
class SeedDoublingSimulationTest {

    private record SimulationStats(int rounds, long totalSequentialLaps, long batchWavesAtCap512, Map<String, BigInteger> finalStock) {}

    private static SimulationStats simulatePlan(
        String label,
        Map<String, Long> initialStock,
        Map<String, Long> demands,
        Plan<String, String> plan,
        long providerBatchCap
    ) {
        Map<String, BigInteger> stock = new HashMap<>();
        initialStock.forEach((k, v) -> stock.put(k, BigInteger.valueOf(v)));

        long totalSequentialLaps = 0L;
        long batchWaves = 0L;
        StringBuilder trace = new StringBuilder();
        trace.append("\n=== ").append(label).append(" ===\n");
        trace.append("Plan rounds: ").append(plan.rounds().size())
            .append(", total cost (crafts): ").append(plan.cost()).append("\n");

        int idx = 0;
        for (Round<String, String> round : plan.rounds()) {
            idx++;
            long laps = round.times().longValueExact();
            totalSequentialLaps += laps;
            trace.append(String.format("  Round #%d (repeat x%d): ", idx, laps));
            for (int s = 0; s < round.steps().size(); s++) {
                Step<String, String> step = round.steps().get(s);
                if (s > 0) trace.append(" -> ");
                trace.append(step.process()).append(" x").append(step.times());
                long stepTimes = step.times().longValueExact();
                long wavesPerLap = (stepTimes + providerBatchCap - 1) / providerBatchCap;
                batchWaves += wavesPerLap * laps;
            }
            trace.append("\n");
        }

        // Verify exact remaining stock matches demands
        demands.forEach((k, v) -> {
            BigInteger actual = plan.remaining().getOrDefault(k, BigInteger.ZERO);
            assertTrue(actual.compareTo(BigInteger.valueOf(v)) >= 0,
                label + ": demand not met for " + k + " expected>=" + v + " got=" + actual);
        });

        trace.append("Summary: rounds=").append(plan.rounds().size())
            .append(", sequentialLaps=").append(totalSequentialLaps)
            .append(", batchWaves(cap=").append(providerBatchCap).append(")=").append(batchWaves)
            .append(", remaining=").append(plan.remaining()).append("\n");
        System.out.println(trace);
        return new SimulationStats(plan.rounds().size(), totalSequentialLaps, batchWaves, plan.remaining());
    }

    @Test
    void netheriteTemplateKeepSeed1000Swords() {
        Map<String, Long> stock = Map.of(
            "template", 1L,
            "diamond", 7_000L,
            "netherrack", 1_000L,
            "diamond_sword", 1_000L,
            "netherite_ingot", 1_000L
        );
        Map<String, Long> demand = Map.of(
            "netherite_sword", 1_000L,
            "template", 1L
        );

        var builder = Dispensatio.<String, String>problem();
        stock.forEach(builder::stock);
        demand.forEach(builder::demand);
        builder.process("dup_template", 1)
            .input(1, "template").input(7, "diamond").input(1, "netherrack")
            .output("template", 2).add();
        builder.process("smith_sword", 1)
            .input(1, "template").input(1, "diamond_sword").input(1, "netherite_ingot")
            .output("netherite_sword", 1).add();

        var solver = builder.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        var stats = simulatePlan("Netherite 1000 Swords (Keep 1 Seed)", stock, demand, solver.plan(), 512L);
        assertEquals(BigInteger.valueOf(1_000), stats.finalStock().get("netherite_sword"));
        assertEquals(BigInteger.ONE, stats.finalStock().get("template"));
        assertEquals(BigInteger.ZERO, stats.finalStock().getOrDefault("diamond", BigInteger.ZERO));
    }

    @Test
    void netheriteTemplateConsumeSeed1000Swords() {
        Map<String, Long> stock = Map.of(
            "template", 1L,
            "diamond", 7_000L,
            "netherrack", 1_000L,
            "diamond_sword", 1_000L,
            "netherite_ingot", 1_000L
        );
        Map<String, Long> demand = Map.of("netherite_sword", 1_000L);

        var builder = Dispensatio.<String, String>problem();
        stock.forEach(builder::stock);
        demand.forEach(builder::demand);
        builder.process("dup_template", 1)
            .input(1, "template").input(7, "diamond").input(1, "netherrack")
            .output("template", 2).add();
        builder.process("smith_sword", 1)
            .input(1, "template").input(1, "diamond_sword").input(1, "netherite_ingot")
            .output("netherite_sword", 1).add();

        var solver = builder.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        var stats = simulatePlan("Netherite 1000 Swords (Consume Seed)", stock, demand, solver.plan(), 512L);
        assertEquals(BigInteger.valueOf(1_000), stats.finalStock().get("netherite_sword"));
        assertEquals(BigInteger.ZERO, stats.finalStock().getOrDefault("template", BigInteger.ZERO));
        assertEquals(BigInteger.valueOf(7), stats.finalStock().get("diamond"));
    }

    @Test
    void twoStepCatalyticDoublingCycle() {
        Map<String, Long> stock = Map.of("A", 1L, "fuel", 1_000L);
        Map<String, Long> demand = Map.of("product", 1_000L, "A", 1L);

        var builder = Dispensatio.<String, String>problem();
        stock.forEach(builder::stock);
        demand.forEach(builder::demand);
        builder.process("a_to_b", 1).input(1, "A").input(1, "fuel").output("B", 1).add();
        builder.process("b_to_2a", 1).input(1, "B").output("A", 2).add();
        builder.process("a_to_prod", 1).input(1, "A").output("product", 1).add();

        var solver = builder.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        simulatePlan("Two-Step Cycle (A->B->2A, 1000 products + 1 seed)", stock, demand, solver.plan(), 512L);
    }

    @Test
    void slowOnePercentGrowthCycle() {
        Map<String, Long> stock = Map.of("A", 100L, "fuel", 1_000L);
        Map<String, Long> demand = Map.of("A", 1_100L);

        var builder = Dispensatio.<String, String>problem();
        stock.forEach(builder::stock);
        demand.forEach(builder::demand);
        builder.process("grow_1pct", 1).input(100, "A").input(1, "fuel").output("A", 101).add();

        var solver = builder.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        simulatePlan("Slow 1% Growth (100A+1fuel->101A, target 1100A)", stock, demand, solver.plan(), 512L);
    }

    @Test
    void coupledSameSccAmplifierAndConsumer() {
        // P_dup and P_use form a single SCC because P_use outputs "residue" that P_recy turns into "fuel",
        // OR P_use returns "seed" while consuming "charged_seed" amplified by P_dup.
        Map<String, Long> stock = Map.of(
            "seed", 1L,
            "diamond", 7_000L,
            "base", 1_000L
        );
        Map<String, Long> demand = Map.of("result", 1_000L, "seed", 1L);

        var builder = Dispensatio.<String, String>problem();
        stock.forEach(builder::stock);
        demand.forEach(builder::demand);
        // P_dup amplifies seed: 1 seed + 7 diamond -> 2 seed + 1 spark
        builder.process("dup_seed", 1)
            .input(1, "seed").input(7, "diamond")
            .output("seed", 2).output("spark", 1).add();
        // P_use consumes 1 seed + 1 spark + 1 base -> 1 result (not returning seed, coupled via spark+seed)
        builder.process("make_result", 1)
            .input(1, "seed").input(1, "spark").input(1, "base")
            .output("result", 1).add();
        // Also add a feedback path P_recycle: 1 result -> 1 seed? No, keep realistic:
        // P_charge: 1 seed -> 1 charged; P_dup: 1 charged + 7 diamond -> 2 seed; P_use: 1 charged + 1 base -> 1 result
        var b2 = Dispensatio.<String, String>problem();
        b2.stock("seed", 1).stock("diamond", 7_000).stock("base", 1_000);
        b2.demand("result", 1_000).demand("seed", 1);
        b2.process("charge", 1).input(1, "seed").output("charged", 1).add();
        b2.process("dup_charged", 1).input(1, "charged").input(7, "diamond").output("seed", 2).add();
        b2.process("make_result", 1).input(1, "charged").input(1, "base").output("result", 1).add();

        var solver = b2.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        var stats = simulatePlan("Shared-Intermediate Cycle (seed->charged, charged->2seed, charged->result)", stock, demand, solver.plan(), 512L);
        assertTrue(stats.totalSequentialLaps() <= 15, "Expected logarithmic laps, got " + stats.totalSequentialLaps());
    }

    @Test
    void nonGrowingCatalystDoesNotTriggerFalseDoubling() {
        // 1 saw (non-growing) + 1 log -> 1 saw + 4 planks + 2 sawdust (growing byproduct);
        // saw must still pack cleanly into 1 single repeated Round without hitting MAX_ROUNDS.
        var builder = Dispensatio.<String, String>problem()
            .stock("saw", 1).stock("log", 1_000)
            .demand("plank", 4_000);
        builder.process("saw_log", 1)
            .input(1, "saw").input(1, "log")
            .output("saw", 1).output("plank", 4).output("sawdust", 2).add();

        var solver = builder.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        var stats = simulatePlan("Non-Growing Catalyst (1 saw + 1000 logs)", Map.of("saw", 1L, "log", 1_000L), Map.of("plank", 4_000L), solver.plan(), 512L);
        assertEquals(1, stats.rounds(), "Non-growing catalyst should stay packed into 1 single round");
        assertEquals(1_000L, stats.totalSequentialLaps());
    }

    @Test
    void netheriteTemplate100kSwordsTimingAndScaling() {
        long n = 100_000L;
        var builder = Dispensatio.<String, String>problem()
            .stock("template", 1).stock("diamond", 7 * n).stock("netherrack", n)
            .stock("diamond_sword", n).stock("netherite_ingot", n)
            .demand("netherite_sword", n).demand("template", 1);
        builder.process("dup_template", 1)
            .input(1, "template").input(7, "diamond").input(1, "netherrack")
            .output("template", 2).add();
        builder.process("smith_sword", 1)
            .input(1, "template").input(1, "diamond_sword").input(1, "netherite_ingot")
            .output("netherite_sword", 1).add();

        long t0 = System.nanoTime();
        var solver = builder.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        long elapsedUs = (System.nanoTime() - t0) / 1_000L;
        var stats = simulatePlan("Netherite 100,000 Swords (Keep 1 Seed, solve=" + elapsedUs + " us)",
            Map.of("template", 1L), Map.of("netherite_sword", n, "template", 1L), solver.plan(), 512L);
        assertEquals(18, stats.rounds()); // 17 doubling waves (2^16 = 65536, rem = 34465) + 1 smith round
        assertEquals(18L, stats.totalSequentialLaps());
        assertEquals(BigInteger.valueOf(n), stats.finalStock().get("netherite_sword"));
        assertEquals(BigInteger.ONE, stats.finalStock().get("template"));
    }
}
