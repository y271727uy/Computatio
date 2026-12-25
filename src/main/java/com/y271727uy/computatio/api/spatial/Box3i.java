package com.y271727uy.computatio.api.spatial;

import java.util.Objects;

/**
 * Inclusive 3D integer axis-aligned bounding box ({@code minX <= maxX}, {@code minY <= maxY}, {@code minZ <= maxZ}).
 *
 * <p>中文：闭区间 3D 整数轴对齐包围盒（要求各轴最小值不大于最大值）。</p>
 */
public record Box3i(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    public Box3i {
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            throw new IllegalArgumentException(
                    "Invalid box bounds: [" + minX + "," + minY + "," + minZ + "]..[" + maxX + "," + maxY + "," + maxZ + "]");
        }
    }

    /** Builds the smallest box containing both {@code a} and {@code b}. */
    public static Box3i spanning(Point3i a, Point3i b) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        return new Box3i(
                Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()),
                Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()));
    }

    /** True when {@code (x, y, z)} lies inside or on the boundary of this box. */
    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    /** True when this box and {@code other} share at least one integer lattice point. */
    public boolean intersects(Box3i other) {
        Objects.requireNonNull(other, "other");
        return minX <= other.maxX && maxX >= other.minX
                && minY <= other.maxY && maxY >= other.minY
                && minZ <= other.maxZ && maxZ >= other.minZ;
    }
}
