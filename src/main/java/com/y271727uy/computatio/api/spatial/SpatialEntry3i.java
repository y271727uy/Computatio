package com.y271727uy.computatio.api.spatial;

/**
 * An indexed 3D coordinate and its non-null value.
 *
 * <p>中文：索引中的一个 3D 坐标及其非空值。</p>
 */
public record SpatialEntry3i<V>(int x, int y, int z, V value) {
    public Point3i point() {
        return new Point3i(x, y, z);
    }
}
