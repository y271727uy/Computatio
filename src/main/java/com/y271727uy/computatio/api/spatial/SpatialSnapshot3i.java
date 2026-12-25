package com.y271727uy.computatio.api.spatial;

import com.y271727uy.computatio.algorithm.spatial.SpatialGrid;

import java.util.Map;
import java.util.Objects;

/**
 * Immutable sparse 3D integer spatial index safe for concurrent reads from any number of threads; see
 * {@link SpatialView3i} for queries.
 *
 * <p>Call {@link #mutableCopy()} to fork an independent editable {@link SpatialIndex3i} in {@code O(1)} time via
 * copy-on-write structural sharing.</p>
 *
 * <p>中文：不可变、线程安全的稀疏 3D 整数空间索引快照，查询方法见 {@link SpatialView3i}。调用 {@link #mutableCopy()} 可在 {@code O(1)}
 * 时间内通过写时复制分叉出独立的可编辑 {@link SpatialIndex3i}。</p>
 */
public final class SpatialSnapshot3i<V> extends SpatialView3i<V> {
    SpatialSnapshot3i(SpatialGrid<V> grid) {
        super(grid);
    }

    /** Builds an immutable snapshot from {@code values}. */
    public static <V> SpatialSnapshot3i<V> build(Map<Point3i, V> values) {
        Objects.requireNonNull(values, "values");
        SpatialIndex3i<V> index = new SpatialIndex3i<>();
        values.forEach(index::put);
        return index.snapshot();
    }

    /** Independent editable copy in {@code O(1)} time via copy-on-write structural sharing. */
    public SpatialIndex3i<V> mutableCopy() {
        return new SpatialIndex3i<>(grid.mutableCopy());
    }
}
