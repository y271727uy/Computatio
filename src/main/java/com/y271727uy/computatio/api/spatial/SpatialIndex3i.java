package com.y271727uy.computatio.api.spatial;

import com.y271727uy.computatio.algorithm.spatial.SpatialGrid;
import com.y271727uy.computatio.api.diff.ChangeSet;

import java.util.Objects;

/**
 * Editable sparse 3D integer spatial index; see {@link SpatialView3i} for queries.
 *
 * <p>Mutable and not thread-safe. Call {@link #snapshot()} to obtain an immutable, thread-safe
 * {@link SpatialSnapshot3i} in {@code O(1)} time via copy-on-write structural sharing: subsequent edits copy only the
 * touched path, never disturbing published snapshots.</p>
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * var index = new SpatialIndex3i<String>();
 * index.put(0, 0, 0, "table");
 * index.put(1, 0, 0, "counter");
 * index.put(1, 2, 0, "cabinet");
 * var snap = index.snapshot();
 * var nearest = snap.nearest(0, 0, 0);
 * }</pre>
 *
 * <p>中文：可编辑的稀疏 3D 整数空间索引，查询方法见 {@link SpatialView3i}。可变且非线程安全；调用 {@link #snapshot()} 可通过写时复制结构共享在
 * {@code O(1)} 时间内产出不可变、线程安全的 {@link SpatialSnapshot3i}，后续写入仅复制被改动的路径节点。</p>
 */
public final class SpatialIndex3i<V> extends SpatialView3i<V> {
    public SpatialIndex3i() {
        this(new SpatialGrid<>());
    }

    SpatialIndex3i(SpatialGrid<V> grid) {
        super(grid);
    }

    /** Associates non-null {@code value} with {@code (x, y, z)}, returning the previous value or {@code null}. */
    public V put(int x, int y, int z, V value) {
        return grid.put(x, y, z, value);
    }

    /** Associates non-null {@code value} with {@code point}, returning the previous value or {@code null}. */
    public V put(Point3i point, V value) {
        Objects.requireNonNull(point, "point");
        return grid.put(point.x(), point.y(), point.z(), value);
    }

    /** Removes {@code (x, y, z)}, returning its previous value or {@code null} if absent. */
    public V remove(int x, int y, int z) {
        return grid.remove(x, y, z);
    }

    /** Removes {@code point}, returning its previous value or {@code null} if absent. */
    public V remove(Point3i point) {
        Objects.requireNonNull(point, "point");
        return grid.remove(point.x(), point.y(), point.z());
    }

    /**
     * Removes all entries inside the inclusive box {@code [minX..maxX] x [minY..maxY] x [minZ..maxZ]}, unlinking fully
     * covered tiles in bulk. Returns the number of entries removed.
     */
    public int removeBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return grid.removeBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** Removes all entries inside {@code box}, returning how many were removed. */
    public int removeBox(Box3i box) {
        Objects.requireNonNull(box, "box");
        return grid.removeBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
    }

    /** Removes all entries. */
    public void clear() {
        grid.clear();
    }

    /**
     * Applies a {@link ChangeSet} of coordinate changes atomically against the current contents. Throws
     * {@link IllegalArgumentException} without mutating this index if an added point is already present or a removed or
     * modified point is missing.
     */
    public void apply(ChangeSet<Point3i, V> changes) {
        Objects.requireNonNull(changes, "changes");
        if (changes.isEmpty()) return;
        for (Point3i p : changes.removed().keySet()) {
            if (!contains(p)) throw new IllegalArgumentException("Removed point is not indexed: " + p);
        }
        for (Point3i p : changes.modified().keySet()) {
            if (!contains(p)) throw new IllegalArgumentException("Modified point is not indexed: " + p);
        }
        for (Point3i p : changes.added().keySet()) {
            if (contains(p)) throw new IllegalArgumentException("Added point is already indexed: " + p);
        }
        changes.removed().keySet().forEach(this::remove);
        changes.modified().forEach(this::put);
        changes.added().forEach(this::put);
    }

    /**
     * Publishes an immutable, thread-safe snapshot of the current contents in {@code O(1)} time via copy-on-write
     * structural sharing.
     */
    public SpatialSnapshot3i<V> snapshot() {
        return new SpatialSnapshot3i<>(grid.snapshot());
    }
}
