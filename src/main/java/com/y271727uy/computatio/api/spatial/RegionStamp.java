package com.y271727uy.computatio.api.spatial;

import com.y271727uy.computatio.algorithm.spatial.LeafStamp;

/**
 * Immutable revision stamp of all internal leaf tiles (occupied or probed empty) touched during a spatial search.
 * Pass to {@link SpatialView3i#isValid(RegionStamp)} to check in {@code O(leafCount)} whether any touched region has
 * changed.
 *
 * <p>中文：一次空间搜索所触及的全部叶子区域（包含有值叶子与被探测的空白边界叶子）的不可变版本戳。
 * 传给 {@link SpatialView3i#isValid(RegionStamp)} 可在 {@code O(leafCount)} 时间内判断相关区域是否发生变更。</p>
 */
public final class RegionStamp {
    final LeafStamp internal;

    RegionStamp(LeafStamp internal) {
        this.internal = internal;
    }

    /** Number of distinct leaf tiles covered by this stamp. */
    public int leafCount() {
        return internal.leafCount();
    }

    public boolean isEmpty() {
        return internal.isEmpty();
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof RegionStamp other && internal.equals(other.internal));
    }

    @Override
    public int hashCode() {
        return internal.hashCode();
    }
}
