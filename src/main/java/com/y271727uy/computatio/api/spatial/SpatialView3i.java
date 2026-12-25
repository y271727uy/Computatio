package com.y271727uy.computatio.api.spatial;

import com.y271727uy.computatio.algorithm.spatial.SpatialGrid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Queries shared by the editable {@link SpatialIndex3i} and the immutable {@link SpatialSnapshot3i}.
 *
 * <p>Backed by a shallow sparse 3D tree (8x8x8 bitmask leaves under 64x64x64 internal nodes and a primitive 3-int root
 * table), covering the full 32-bit signed {@code int} coordinate range without recursion. Callback queries
 * ({@code forEach*}) allocate no per-entry wrappers. K-NN queries use exact overflow-free squared Euclidean distance
 * with deterministic tie-breaking by {@code (distanceSquared, x, y, z)}.</p>
 *
 * <p>中文：可编辑的 {@link SpatialIndex3i} 与不可变快照 {@link SpatialSnapshot3i} 共用的查询视图。
 * 底层采用浅层稀疏 3D 格点树（8x8x8 位图叶子 + 64x64x64 内部节点 + 原始三元组根表），支持完整 32 位整数坐标且全程无递归。
 * 回调式查询（{@code forEach*}）不分配逐元素包装对象；K-NN 采用无溢出精确平方距离，并按 {@code (平方距离, x, y, z)} 确定性打破平局。</p>
 */
public abstract sealed class SpatialView3i<V> permits SpatialIndex3i, SpatialSnapshot3i {
    final SpatialGrid<V> grid;

    SpatialView3i(SpatialGrid<V> grid) {
        this.grid = grid;
    }

    /** Value at {@code (x, y, z)}, or {@code null} if absent. */
    public V get(int x, int y, int z) {
        return grid.get(x, y, z);
    }

    /** Value at {@code point}, or {@code null} if absent. */
    public V get(Point3i point) {
        Objects.requireNonNull(point, "point");
        return grid.get(point.x(), point.y(), point.z());
    }

    /** True when {@code (x, y, z)} is occupied. */
    public boolean contains(int x, int y, int z) {
        return grid.contains(x, y, z);
    }

    /** True when {@code point} is occupied. */
    public boolean contains(Point3i point) {
        Objects.requireNonNull(point, "point");
        return grid.contains(point.x(), point.y(), point.z());
    }

    /** Number of indexed coordinates. */
    public int size() {
        return grid.size();
    }

    public boolean isEmpty() {
        return grid.isEmpty();
    }

    /** Monotonic modification counter; increments on every mutating operation that changes the index. */
    public long version() {
        return grid.version();
    }

    /** Creates a non-thread-safe local path-caching cursor for fast clustered lookups and neighbor probes. */
    public SpatialAccessor3i<V> accessor() {
        return new SpatialAccessor3i<>(grid.accessor());
    }

    /**
     * True when every leaf tile recorded in {@code stamp} (occupied or probed empty) still has the exact same revision.
     * Runs in {@code O(stamp.leafCount())}.
     */
    public boolean isValid(RegionStamp stamp) {
        Objects.requireNonNull(stamp, "stamp");
        return grid.isValid(stamp.internal);
    }

    /** Visits every indexed coordinate and value without building a list, in no guaranteed global order. */
    public void forEach(SpatialConsumer3i<? super V> consumer) {
        Objects.requireNonNull(consumer, "consumer");
        grid.forEach(consumer::accept);
    }

    /** Visits every entry inside the inclusive box {@code [minX..maxX] x [minY..maxY] x [minZ..maxZ]}. */
    public void forEachInBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
            SpatialConsumer3i<? super V> consumer) {
        Objects.requireNonNull(consumer, "consumer");
        grid.forEachInBox(minX, minY, minZ, maxX, maxY, maxZ, consumer::accept);
    }

    /** Visits every entry inside {@code box}. */
    public void forEachInBox(Box3i box, SpatialConsumer3i<? super V> consumer) {
        Objects.requireNonNull(box, "box");
        forEachInBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ(), consumer);
    }

    /** Unmodifiable list of all entries inside {@code box}. */
    public List<SpatialEntry3i<V>> inBox(Box3i box) {
        List<SpatialEntry3i<V>> out = new ArrayList<>();
        forEachInBox(box, (x, y, z, v) -> out.add(new SpatialEntry3i<>(x, y, z, v)));
        return Collections.unmodifiableList(out);
    }

    /** Visits every entry whose Euclidean distance from {@code (cx, cy, cz)} is {@code <= radius}. */
    public void forEachWithinRadius(int cx, int cy, int cz, double radius, SpatialConsumer3i<? super V> consumer) {
        Objects.requireNonNull(consumer, "consumer");
        grid.forEachWithinRadius(cx, cy, cz, radius, consumer::accept);
    }

    /** Unmodifiable list of all entries whose Euclidean distance from {@code center} is {@code <= radius}. */
    public List<SpatialEntry3i<V>> withinRadius(Point3i center, double radius) {
        Objects.requireNonNull(center, "center");
        List<SpatialEntry3i<V>> out = new ArrayList<>();
        forEachWithinRadius(center.x(), center.y(), center.z(), radius,
                (x, y, z, v) -> out.add(new SpatialEntry3i<>(x, y, z, v)));
        return Collections.unmodifiableList(out);
    }

    /** Nearest entry to {@code (cx, cy, cz)}, or {@code null} when empty. */
    public SpatialEntry3i<V> nearest(int cx, int cy, int cz) {
        return nearest(cx, cy, cz, Double.POSITIVE_INFINITY, null);
    }

    /**
     * Nearest entry to {@code (cx, cy, cz)} within {@code maxRadius} whose value satisfies {@code filter} (or all
     * values when {@code filter} is {@code null}), or {@code null} if none matches.
     */
    public SpatialEntry3i<V> nearest(int cx, int cy, int cz, double maxRadius, Predicate<? super V> filter) {
        List<SpatialGrid.Entry<V>> found = grid.kNearest(cx, cy, cz, 1, maxRadius, filter);
        if (found.isEmpty()) return null;
        SpatialGrid.Entry<V> e = found.get(0);
        return new SpatialEntry3i<>(e.x(), e.y(), e.z(), e.value());
    }

    /** Up to {@code k} nearest entries to {@code (cx, cy, cz)}, ordered nearest first. */
    public List<SpatialEntry3i<V>> kNearest(int cx, int cy, int cz, int k) {
        return kNearest(cx, cy, cz, k, Double.POSITIVE_INFINITY, null);
    }

    /**
     * Up to {@code k} nearest entries to {@code (cx, cy, cz)} within {@code maxRadius} whose values satisfy
     * {@code filter} (or all values when {@code filter} is {@code null}), ordered by exact
     * {@code (distanceSquared, x, y, z)}.
     */
    public List<SpatialEntry3i<V>> kNearest(int cx, int cy, int cz, int k, double maxRadius,
            Predicate<? super V> filter) {
        List<SpatialGrid.Entry<V>> found = grid.kNearest(cx, cy, cz, k, maxRadius, filter);
        if (found.isEmpty()) return List.of();
        List<SpatialEntry3i<V>> out = new ArrayList<>(found.size());
        for (SpatialGrid.Entry<V> e : found) {
            out.add(new SpatialEntry3i<>(e.x(), e.y(), e.z(), e.value()));
        }
        return Collections.unmodifiableList(out);
    }
}
