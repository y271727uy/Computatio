package com.y271727uy.computatio.api.dispensatio;

import static org.junit.jupiter.api.Assertions.*;

import com.y271727uy.computatio.api.dispensatio.Solver.Status;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DispensatioPriorityTest {
    private static <N, P> Map<P, BigInteger> counts(Plan<N, P> plan) {
        var totals = new HashMap<P, BigInteger>();
        for (var round : plan.rounds()) {
            for (var step : round.steps()) {
                totals.merge(step.process(), step.times().multiply(round.times()), BigInteger::add);
            }
        }
        return totals;
    }

    @Test
    void higherPriorityMultiStepBeatsLowerPriorityBulkInBothStrategies() {
        var builder = Dispensatio.<String, String>problem()
            .stock("iron_ore", 100)
            .stock("iron_block", 100)
            .demand("iron_ingot", 18);
        builder.process("unpack_low", 1).priority(0).input(1, "iron_block").output("iron_ingot", 9).add();
        builder.process("crush", 1).priority(0).input(1, "iron_ore").output("iron_dust", 1).add();
        builder.process("smelt_high", 1).priority(10).input(1, "iron_dust").output("iron_ingot", 1).add();

        var problem = builder.build();
        for (var strategy : Strategy.values()) {
            var solver = problem.solver(strategy);
            assertEquals(Status.SOLVED, solver.solve(), "strategy=" + strategy);
            var plan = solver.plan();
            var used = counts(plan);
            assertEquals(BigInteger.valueOf(18), used.get("smelt_high"), "strategy=" + strategy);
            assertEquals(BigInteger.valueOf(18), used.get("crush"), "strategy=" + strategy);
            assertNull(used.get("unpack_low"), "strategy=" + strategy);
            assertEquals(BigInteger.valueOf(36), plan.cost(), "plan.cost() must report exact original cost");
            assertEquals(plan.cost(), solver.cost());
            assertTrue(solver.lowerBound().compareTo(plan.cost()) <= 0);
        }
    }

    @Test
    void equalPriorityStillPrefersFewerStepsAndLowerCost() {
        var builder = Dispensatio.<String, String>problem()
            .stock("ore", 100)
            .stock("block", 100)
            .demand("ingot", 9);
        builder.process("crush", 1).priority(5).input(1, "ore").output("dust", 1).add();
        builder.process("smelt", 1).priority(5).input(1, "dust").output("ingot", 1).add();
        builder.process("unpack", 1).priority(5).input(1, "block").output("ingot", 9).add();

        var solver = builder.build().solver(Strategy.CHEAP);
        assertEquals(Status.SOLVED, solver.solve());
        var used = counts(solver.plan());
        assertEquals(BigInteger.ONE, used.get("unpack"));
        assertNull(used.get("smelt"));
        assertEquals(BigInteger.ONE, solver.cost());
    }

    @Test
    void soleProducerWithNegativePriorityDoesNotPenalizeUpstream() {
        // Intermediate "sub" has only one producer, whose provider happens to be priority -50.
        // That must NOT cause target's priority 0 recipe (using sub) to lose to priority -1.
        var builder = Dispensatio.<String, String>problem()
            .stock("raw_sub", 20)
            .stock("raw_alt", 20)
            .demand("final", 10);
        builder.process("make_sub_only", 1).priority(-50).input(1, "raw_sub").output("sub", 1).add();
        builder.process("make_final_primary", 1).priority(0).input(1, "sub").output("final", 1).add();
        builder.process("make_final_fallback", 1).priority(-1).input(1, "raw_alt").output("final", 1).add();

        var solver = builder.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        var used = counts(solver.plan());
        assertEquals(BigInteger.TEN, used.get("make_final_primary"));
        assertEquals(BigInteger.TEN, used.get("make_sub_only"));
        assertNull(used.get("make_final_fallback"));
        assertEquals(BigInteger.valueOf(20), solver.cost());
    }

    @Test
    void spillsOverAcrossThreePriorityTiersAndReportsRealCost() {
        var builder = Dispensatio.<String, String>problem()
            .stock("mat_a", 60)
            .stock("mat_b", 10)
            .stock("mat_c", 10)
            .demand("target", 90);
        builder.process("tier_low", 1).priority(-10).input(1, "mat_c").output("target", 64).add();
        builder.process("tier_mid", 1).priority(0).input(1, "mat_b").output("target", 9).add();
        builder.process("tier_high", 1).priority(10).input(1, "mat_a").output("target", 1).add();

        var solver90 = builder.build().solver();
        assertEquals(Status.SOLVED, solver90.solve());
        var plan90 = solver90.plan();
        var used90 = counts(plan90);
        assertEquals(BigInteger.valueOf(54), used90.get("tier_high"));
        assertEquals(BigInteger.valueOf(4), used90.get("tier_mid"));
        assertNull(used90.get("tier_low"));
        // Real cost is 54*1 + 4*1 = 58 (never distorted by internal priority penalty weights).
        assertEquals(BigInteger.valueOf(58), plan90.cost());
        assertEquals(BigInteger.valueOf(58), solver90.cost());
        assertTrue(solver90.lowerBound().compareTo(plan90.cost()) <= 0);

        // Reuse builder with demand=96: exhausts all 60 of high + 4 of mid + 0 of low.
        builder.demand("target", 96);
        var solver96 = builder.build().solver();
        assertEquals(Status.SOLVED, solver96.solve());
        var used96 = counts(solver96.plan());
        assertEquals(BigInteger.valueOf(60), used96.get("tier_high"));
        assertEquals(BigInteger.valueOf(4), used96.get("tier_mid"));
        assertNull(used96.get("tier_low"));
        assertEquals(BigInteger.valueOf(64), solver96.cost());
    }

    @Test
    void unrequestedByproductDoesNotAllowLowerPriorityToBypass() {
        var builder = Dispensatio.<String, String>problem()
            .stock("raw_a", 50)
            .stock("raw_b", 50)
            .demand("ingot", 18);
        builder.process("low_with_slag", 1).priority(0)
            .input(1, "raw_b")
            .output("ingot", 9).output("slag", 1).add();
        builder.process("high_clean", 1).priority(10)
            .input(1, "raw_a")
            .output("ingot", 1).add();

        var solver = builder.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        var used = counts(solver.plan());
        assertEquals(BigInteger.valueOf(18), used.get("high_clean"));
        assertNull(used.get("low_with_slag"));
    }

    @Test
    void nestedHighPriorityUsesDeepFallbackBeforeOuterLowPriority() {
        var builder = Dispensatio.<String, String>problem()
            .stock("dust", 10)
            .stock("raw_low", 10)
            .demand("x", 5);
        builder.process("x_low", 1).priority(0).input(1, "raw_low").output("x", 1).add();
        builder.process("x_high", 1).priority(10).input(1, "y").output("x", 1).add();
        builder.process("y_low", 1).priority(0).input(1, "dust").output("y", 1).add();
        builder.process("y_high", 1).priority(5).input(1, "ore").output("y", 1).add();

        var solver = builder.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        var used = counts(solver.plan());
        assertEquals(BigInteger.valueOf(5), used.get("x_high"));
        assertEquals(BigInteger.valueOf(5), used.get("y_low"));
        assertNull(used.get("x_low"));
        assertEquals(BigInteger.TEN, solver.cost());
    }

    @Test
    void identicalProcessesKeepHigherPriorityOne() {
        var builder = Dispensatio.<String, String>problem()
            .stock("in", 10)
            .demand("out", 5);
        builder.process("provider_low", 1).priority(0).input(1, "in").output("out", 1).add();
        builder.process("provider_high", 1).priority(10).input(1, "in").output("out", 1).add();

        var solver = builder.build().solver();
        assertEquals(Status.SOLVED, solver.solve());
        var used = counts(solver.plan());
        assertEquals(BigInteger.valueOf(5), used.get("provider_high"));
        assertNull(used.get("provider_low"));
    }

    @Test
    void impossibleAcrossAllTiersStillProvesImpossibilityAndFindsShortage() {
        var builder = Dispensatio.<String, String>problem()
            .stock("a", 2)
            .stock("b", 1)
            .demand("target", 10);
        builder.process("high", 1).priority(10).input(1, "a").output("target", 1).add();
        builder.process("low", 1).priority(0).input(1, "b").output("target", 1).add();

        var solver = builder.build().solver();
        assertEquals(Status.IMPOSSIBLE, solver.solve());
        assertNotNull(solver.impossibility());
        var shortage = solver.shortage();
        assertTrue(shortage.isPresent());
        assertFalse(shortage.get().isEmpty());
    }
}
