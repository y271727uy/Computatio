package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;

import java.util.List;

/**
 * Turns approximate row prices into whole weights that hold exactly: no process may yield more weight than it takes
 * in plus its cost. Then the weight which is demanded beyond the stock has to be paid for by costs, whatever is
 * executed how often. Without costs it cannot be made up for at all.
 */
final class Weights {
    private static final int MAX_SWEEPS = 200;
    private static final int DIGITS = 50;
    private static final int MAX_BITS = 4096;

    private Weights() {
    }

    /** Weights which prove that the demand cannot be met, or null. */
    static PlannerAmount[] impossible(Model<?, ?> model, List<Integer> usable, Balance balance) {
        double[] prices = balance.prices();
        if (prices != null) {
            var small = small(model, usable, prices);
            if (small != null) return small;
        }
        for (int bits = 256; bits <= MAX_BITS; bits *= 4) {
            var exact = balance.wholePrices(bits);
            if (exact != null && holds(model, usable, exact, null) && missing(model, exact).signum() > 0) return exact;
        }
        if (prices == null) return null;
        double most = 0;
        for (double price : prices) most = Math.max(most, price);
        if (most == 0) return null;
        double least = most;
        for (double price : prices) if (price > 0) least = Math.min(least, price);
        // The smallest ones are either errors, or what everything else is made of a great many times over.
        int range = Math.getExponent(most) - Math.getExponent(least);
        for (int digits : range > 36 ? new int[]{DIGITS, DIGITS + range} : new int[]{DIGITS}) {
            var weights = round(prices, Math.getExponent(most), digits == DIGITS ? 1e-11 * most : 0, digits);
            if (settle(model, usable, weights, null, MAX_SWEEPS) && missing(model, weights).signum() > 0) return weights;
        }
        return null;
    }

    private static PlannerAmount[] small(Model<?, ?> model, List<Integer> usable, double[] prices) {
        double most = 0, least = Double.MAX_VALUE;
        for (double price : prices) most = Math.max(most, price);
        for (double price : prices) if (price > 1e-9 * most) least = Math.min(least, price);
        if (most == 0) return null;
        // Prefer small numbers, which are usually the true ones.
        if (most / least < 1e6) for (int factor = 1; factor <= 60; factor++) {
            var small = new PlannerAmount[prices.length];
            boolean whole = true;
            for (int n = 0; n < prices.length && whole; n++) {
                double exact = prices[n] / least * factor;
                whole = Math.abs(exact - Math.rint(exact)) < 1e-6 * Math.max(1, exact);
                small[n] = PlannerAmount.of((long) Math.rint(exact));
            }
            if (whole && holds(model, usable, small, null) && missing(model, small).signum() > 0) return small;
        }
        return null;
    }

    /** A cost that no solution can stay below. */
    static PlannerAmount bound(Model<?, ?> model, List<Integer> usable, double[] prices) {
        double most = 0;
        for (double price : prices) most = Math.max(most, price);
        if (most == 0) return PlannerAmount.ZERO;
        int exponent = Math.min(DIGITS, Math.getExponent(most));
        var unit = PlannerAmount.ONE.shiftLeft(DIGITS - exponent);
        var weights = round(prices, exponent, 1e-13 * most, DIGITS);
        // Around loops, weights may settle very slowly. Making all of them smaller at once also makes them hold.
        var whole = PlannerAmount.ONE.shiftLeft(DIGITS);
        var part = settle(model, usable, weights, unit, 4) ? whole : part(model, usable, weights, unit, whole);
        return missing(model, weights).max(PlannerAmount.ZERO).multiply(part).ceilDiv(unit.multiply(whole));
    }

    /** The largest part of {@code whole} by which the weights can be multiplied so that they hold. */
    private static PlannerAmount part(Model<?, ?> model, List<Integer> usable, PlannerAmount[] weights, PlannerAmount unit, PlannerAmount whole) {
        var part = whole;
        for (int p : usable) {
            var process = model.processes.get(p);
            var gained = yielded(process, weights).subtract(paid(process, weights, null));
            if (gained.signum() > 0) part = part.min(unit.multiply(process.cost()).multiply(whole).divide(gained));
        }
        return part;
    }

    private static PlannerAmount[] round(double[] prices, int exponent, double least, int digits) {
        var result = new PlannerAmount[prices.length];
        for (int n = 0; n < prices.length; n++) {
            double scaled = prices[n] > least ? Math.scalb(prices[n], digits - exponent) : 0;
            result[n] = scaled < 1e18 ? PlannerAmount.of((long) scaled) : PlannerAmount.of(Model.whole(scaled));
        }
        return result;
    }

    static PlannerAmount missing(Model<?, ?> model, PlannerAmount[] weights) {
        var sum = PlannerAmount.ZERO;
        for (int n = 0; n < weights.length; n++) if (weights[n].signum() != 0) {
            sum = sum.add(model.demand[n].subtract(model.stock[n]).multiply(weights[n]));
        }
        return sum;
    }

    /** Lowers weights until they hold. False if that takes too long. */
    private static boolean settle(Model<?, ?> model, List<Integer> usable, PlannerAmount[] weights, PlannerAmount unit, int sweeps) {
        for (int sweep = 0; sweep < sweeps; sweep++) {
            boolean changed = false;
            for (int p : usable) {
                var process = model.processes.get(p);
                var yielded = yielded(process, weights);
                if (yielded.signum() == 0) continue;
                var paid = paid(process, weights, unit);
                if (yielded.compareTo(paid) <= 0) continue;
                changed = true;
                for (int output : process.outputs()) weights[output] = weights[output].multiply(paid).divide(yielded);
            }
            if (!changed) return true;
        }
        return false;
    }

    static boolean holds(Model<?, ?> model, List<Integer> usable, PlannerAmount[] weights, PlannerAmount unit) {
        for (int p : usable) {
            var process = model.processes.get(p);
            if (yielded(process, weights).compareTo(paid(process, weights, unit)) > 0) return false;
        }
        return true;
    }

    private static PlannerAmount yielded(Model.Process process, PlannerAmount[] weights) {
        var sum = PlannerAmount.ZERO;
        for (int o = 0; o < process.outputs().length; o++) sum = sum.add(weights[process.outputs()[o]].multiply(process.yields()[o]));
        return sum;
    }

    private static PlannerAmount paid(Model.Process process, PlannerAmount[] weights, PlannerAmount unit) {
        var sum = unit == null ? PlannerAmount.ZERO : unit.multiply(process.cost());
        for (int s = 0; s < process.needs().length; s++) {
            var least = weights[process.options()[s][0]];
            for (int option : process.options()[s]) least = least.min(weights[option]);
            sum = sum.add(least.multiply(process.needs()[s]));
        }
        return sum;
    }
}
