package com.y271727uy.computatio.algorithm.linear;

import java.math.BigInteger;
import java.util.Arrays;

/**
 * Solves the equations of a basis to any number of digits. Each pass calculates in doubles what the last one left
 * over, while the remainder itself is kept in whole numbers, so every pass adds about as many digits as a double has.
 */
final class Refinement {
    private final SparseBasis basis;
    private final int[][] rowsOf;
    private final double[][] amountsOf;
    // Every amount is a whole multiple of 2^-fraction.
    private final int fraction;

    Refinement(SparseBasis basis, int[][] rowsOf, double[][] amountsOf) {
        this.basis = basis;
        this.rowsOf = rowsOf;
        this.amountsOf = amountsOf;
        int most = 0;
        for (double[] amounts : amountsOf) for (double amount : amounts) if (amount != 0) {
            most = Math.max(most, 52 - Math.getExponent(amount) - Long.numberOfTrailingZeros(significand(amount)));
        }
        fraction = most;
    }

    /** Amounts of the basic variables that yield {@code right}, or null. Everything is in units of 2^-bits. */
    BigInteger[] solve(BigInteger[] right, int bits) { return refine(right, bits, false); }

    /** Row prices that explain {@code right} of the basic variables, or null. Everything is in units of 2^-bits. */
    BigInteger[] solveTransposed(BigInteger[] right, int bits) { return refine(right, bits, true); }

    private BigInteger[] refine(BigInteger[] right, int bits, boolean transposed) {
        var result = new BigInteger[right.length];
        Arrays.fill(result, BigInteger.ZERO);
        int before = Integer.MAX_VALUE;
        while (true) {
            var rest = rest(right, result, transposed);
            int size = 0;
            for (var each : rest) size = Math.max(size, each.bitLength());
            if (size <= fraction + 1) return result;
            // No more progress: fine if only the last digits are affected.
            if (size > before - 8) return Math.min(size, before) <= fraction + bits / 4 ? result : null;
            before = size;
            double[] x = new double[rest.length];
            for (int i = 0; i < x.length; i++) {
                x[i] = size > 62 ? Math.scalb(rest[i].shiftRight(size - 62).doubleValue(), -62) : Math.scalb(rest[i].doubleValue(), -size);
            }
            if (transposed) basis.solveTransposed(x);
            else basis.solve(x);
            for (int i = 0; i < x.length; i++) {
                if (!Double.isFinite(x[i])) return null;
                if (x[i] != 0) result[i] = result[i].add(times(BigInteger.ONE, x[i], size - fraction));
            }
        }
    }

    /** What the result does not account for yet, in units of 2^-(bits + fraction). */
    private BigInteger[] rest(BigInteger[] right, BigInteger[] result, boolean transposed) {
        var rest = new BigInteger[right.length];
        for (int i = 0; i < rest.length; i++) rest[i] = right[i].shiftLeft(fraction);
        for (int i = 0; i < rest.length; i++) {
            int variable = basis.basic[i];
            if (variable >= rowsOf.length) {
                int row = variable - rowsOf.length;
                if (transposed) rest[i] = rest[i].subtract(result[row].shiftLeft(fraction));
                else rest[row] = rest[row].subtract(result[i].shiftLeft(fraction));
                continue;
            }
            if (!transposed && result[i].signum() == 0) continue;
            for (int k = 0; k < rowsOf[variable].length; k++) {
                int row = rowsOf[variable][k];
                double amount = amountsOf[variable][k];
                if (transposed) rest[i] = rest[i].subtract(times(result[row], amount, fraction));
                else rest[row] = rest[row].subtract(times(result[i], amount, fraction));
            }
        }
        return rest;
    }

    private static long significand(double value) { return Double.doubleToRawLongBits(value) & (1L << 52) - 1 | 1L << 52; }

    /** {@code by * value * 2^shift}, rounded down. */
    private static BigInteger times(BigInteger by, double value, int shift) {
        if (value == 0 || by.signum() == 0) return BigInteger.ZERO;
        if (Math.abs(value) < Double.MIN_NORMAL) return BigInteger.ZERO;
        long whole = significand(value);
        int zeros = Long.numberOfTrailingZeros(whole);
        whole >>= zeros;
        return by.multiply(BigInteger.valueOf(value < 0 ? -whole : whole)).shiftLeft(Math.getExponent(value) - 52 + zeros + shift);
    }

    /** The smallest whole numbers in the same proportion as these multiples of 2^-bits, or null if none are small enough. */
    static BigInteger[] whole(BigInteger[] values, int bits) {
        // Each value is taken for the first fraction that comes this close.
        int close = bits / 3 + 24;
        var one = BigInteger.ONE.shiftLeft(bits);
        var common = BigInteger.ONE;
        for (var value : values) {
            var left = value.multiply(common).abs();
            var rest = left.mod(one);
            // Denominators of the continued fraction of the rest.
            BigInteger a = one, b = rest, before = BigInteger.ZERO, denominator = BigInteger.ONE;
            while (b.bitLength() > close + denominator.bitLength()) {
                var parts = a.divideAndRemainder(b);
                var next = parts[0].multiply(denominator).add(before);
                before = denominator;
                denominator = next;
                a = b;
                b = parts[1];
                if (denominator.bitLength() > bits / 4) return null;
            }
            common = common.multiply(denominator);
            if (common.bitLength() > bits / 3) return null;
        }
        var result = new BigInteger[values.length];
        var divisor = BigInteger.ZERO;
        var half = one.shiftRight(1);
        for (int i = 0; i < result.length; i++) {
            result[i] = values[i].multiply(common).add(half).shiftRight(bits);
            divisor = divisor.gcd(result[i]);
        }
        if (divisor.signum() == 0) return null;
        for (int i = 0; i < result.length; i++) result[i] = result[i].divide(divisor);
        return result;
    }
}
