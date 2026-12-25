package com.y271727uy.computatio.api.spatial;

import com.y271727uy.computatio.algorithm.spatial.ExactDistSq;

/**
 * Immutable 3D signed integer lattice coordinate covering the full 32-bit {@code int} range.
 *
 * <p>中文：不可变的 3D 有符号整数格点坐标，覆盖完整 32 位 {@code int} 范围。</p>
 */
public record Point3i(int x, int y, int z) {
    /** Returns the translated point {@code (x + dx, y + dy, z + dz)}. */
    public Point3i offset(int dx, int dy, int dz) {
        return new Point3i(x + dx, y + dy, z + dz);
    }

    /** Overflow-free squared Euclidean distance as a {@code double}. */
    public double distanceSquaredTo(int ox, int oy, int oz) {
        return ExactDistSq.pointToPointDouble(x, y, z, ox, oy, oz);
    }

    /** Overflow-free squared Euclidean distance to {@code other}. */
    public double distanceSquaredTo(Point3i other) {
        return distanceSquaredTo(other.x, other.y, other.z);
    }

    /** Overflow-free Manhattan distance as a {@code long}. */
    public long manhattanDistanceTo(int ox, int oy, int oz) {
        return Math.abs((long) x - (long) ox)
                + Math.abs((long) y - (long) oy)
                + Math.abs((long) z - (long) oz);
    }

    /** Overflow-free Chebyshev distance as a {@code long}. */
    public long chebyshevDistanceTo(int ox, int oy, int oz) {
        long dx = Math.abs((long) x - (long) ox);
        long dy = Math.abs((long) y - (long) oy);
        long dz = Math.abs((long) z - (long) oz);
        return Math.max(dx, Math.max(dy, dz));
    }
}
