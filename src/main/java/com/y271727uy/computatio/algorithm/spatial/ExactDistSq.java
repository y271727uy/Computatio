package com.y271727uy.computatio.algorithm.spatial;

/**
 * Exact, overflow-free squared Euclidean distance arithmetic across the full 32-bit signed {@code int} coordinate
 * space. For any two 32-bit coordinates, {@code |dx| <= 2^32 - 1}, so {@code dx^2 < 2^64} fits in an unsigned 64-bit
 * integer and {@code dx^2 + dy^2 + dz^2 < 3 * 2^64} fits exactly in {@code (carry, low)} with {@code carry in 0..2}.
 */
public final class ExactDistSq {
    private static final double TWO_POW_64 = 0x1.0p64;

    private ExactDistSq() {
    }

    /** Exact unsigned 128-bit value {@code carry * 2^64 + unsigned(low)} for a squared distance. */
    public static final class Value {
        public int carry;
        public long low;

        public void set(int carry, long low) {
            this.carry = carry;
            this.low = low;
        }

        public double toDouble() {
            return ExactDistSq.toDouble(carry, low);
        }
    }

    public static void pointToPoint(int x1, int y1, int z1, int x2, int y2, int z2, Value out) {
        long dx = absDiff(x1, x2);
        long dy = absDiff(y1, y2);
        long dz = absDiff(z1, z2);
        sumSquares(dx, dy, dz, out);
    }

    public static void pointToBox(int cx, int cy, int cz,
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ, Value out) {
        long dx = axisGap(cx, minX, maxX);
        long dy = axisGap(cy, minY, maxY);
        long dz = axisGap(cz, minZ, maxZ);
        sumSquares(dx, dy, dz, out);
    }

    public static double pointToPointDouble(int x1, int y1, int z1, int x2, int y2, int z2) {
        long dx = absDiff(x1, x2);
        long dy = absDiff(y1, y2);
        long dz = absDiff(z1, z2);
        return sumSquaresDouble(dx, dy, dz);
    }

    public static double pointToBoxDouble(int cx, int cy, int cz,
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        long dx = axisGap(cx, minX, maxX);
        long dy = axisGap(cy, minY, maxY);
        long dz = axisGap(cz, minZ, maxZ);
        return sumSquaresDouble(dx, dy, dz);
    }

    public static int compare(int carryA, long lowA, int carryB, long lowB) {
        int cmp = Integer.compare(carryA, carryB);
        return cmp != 0 ? cmp : Long.compareUnsigned(lowA, lowB);
    }

    public static double toDouble(int carry, long low) {
        double lo = low >= 0L ? (double) low : ((double) (low >>> 1) * 2.0 + (low & 1L));
        return carry == 0 ? lo : Math.fma(carry, TWO_POW_64, lo);
    }

    /** True when the exact squared distance {@code (carry, low)} is {@code <= radius^2}. */
    public static boolean withinRadius(int carry, long low, double radius) {
        if (Double.isInfinite(radius)) return true;
        double limit = radius * radius;
        if (Double.isInfinite(limit)) return true;
        return toDouble(carry, low) <= limit;
    }

    /** Safe lower-bound pruning check against {@code radius}: returns true only if strictly outside. */
    public static boolean exceedsRadius(int carry, long low, double radius) {
        if (Double.isInfinite(radius)) return false;
        double limit = radius * radius;
        if (Double.isInfinite(limit)) return false;
        return toDouble(carry, low) > Math.nextUp(limit);
    }

    public static int clampSub(int center, long radiusCeil) {
        long v = (long) center - radiusCeil;
        return v <= Integer.MIN_VALUE ? Integer.MIN_VALUE : (int) v;
    }

    public static int clampAdd(int center, long radiusCeil) {
        long v = (long) center + radiusCeil;
        return v >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) v;
    }

    private static long absDiff(int a, int b) {
        return a >= b ? (long) a - (long) b : (long) b - (long) a;
    }

    private static long axisGap(int c, int min, int max) {
        if (c < min) return (long) min - (long) c;
        if (c > max) return (long) c - (long) max;
        return 0L;
    }

    private static void sumSquares(long dx, long dy, long dz, Value out) {
        long s1 = dx * dx;
        long s2 = dy * dy;
        long s3 = dz * dz;
        long sum12 = s1 + s2;
        int carry = Long.compareUnsigned(sum12, s1) < 0 ? 1 : 0;
        long total = sum12 + s3;
        if (Long.compareUnsigned(total, sum12) < 0) carry++;
        out.carry = carry;
        out.low = total;
    }

    private static double sumSquaresDouble(long dx, long dy, long dz) {
        double fx = (double) dx;
        double fy = (double) dy;
        double fz = (double) dz;
        return fx * fx + fy * fy + fz * fz;
    }
}
