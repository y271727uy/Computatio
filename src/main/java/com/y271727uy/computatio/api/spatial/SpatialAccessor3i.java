package com.y271727uy.computatio.api.spatial;

import com.y271727uy.computatio.algorithm.spatial.SpatialGrid;

/**
 * Local path-caching cursor bound to a {@link SpatialView3i}. Accelerates clustered point lookups and neighbor probes
 * by caching the most recently visited internal and leaf tiles.
 *
 * <p>Not thread-safe: create one per thread or per traversal. When bound to a mutable {@link SpatialIndex3i}, cached
 * references refresh automatically after structural mutations.</p>
 *
 * <p>中文：绑定到 {@link SpatialView3i} 的局部路径缓存游标，通过缓存最近访问的内部/叶子节点加速局部密集点查与邻域探测。
 * 非线程安全（每线程或每次遍历创建一个）；绑定到可变 {@link SpatialIndex3i} 时会在结构变更后自动刷新。</p>
 */
public final class SpatialAccessor3i<V> {
    private final SpatialGrid.Accessor<V> accessor;

    SpatialAccessor3i(SpatialGrid.Accessor<V> accessor) {
        this.accessor = accessor;
    }

    /** Value at {@code (x, y, z)}, or {@code null} if absent. */
    public V get(int x, int y, int z) {
        return accessor.get(x, y, z);
    }

    /** Value at {@code point}, or {@code null} if absent. */
    public V get(Point3i point) {
        return accessor.get(point.x(), point.y(), point.z());
    }

    /** True when {@code (x, y, z)} is occupied. */
    public boolean contains(int x, int y, int z) {
        return accessor.contains(x, y, z);
    }

    /** Monotonic revision of the leaf tile containing {@code (x, y, z)}, or {@code 0} if that leaf is empty. */
    public long leafRevision(int x, int y, int z) {
        return accessor.leafRevision(x, y, z);
    }
}
