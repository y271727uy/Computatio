package com.y271727uy.computatio.api.spatial;

import com.y271727uy.computatio.algorithm.spatial.GridSearch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Iterative, zero-recursion breadth-first connectivity search over a {@link SpatialView3i} driven by any caller-defined
 * neighbor rule (directed or undirected).
 *
 * <p>Only occupied entries in the spatial index are expanded, skipping empty space via a path-cached accessor. Every
 * traversed or probed boundary leaf tile is recorded in the returned {@link RegionStamp}, allowing callers to validate
 * cached results via {@link SpatialView3i#isValid(RegionStamp)} in {@code O(touched leaves)}.</p>
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * var result = SpatialSearch3i.traverse(index, 0, 0, 0, (x, y, z, value, sink) -> {
 *     SpatialSearch3i.emitCardinal6(x, y, z, sink);
 *     if ("counter".equals(value) && y <= Integer.MAX_VALUE - 2) {
 *         sink.accept(x, y + 2, z); // custom directed jump edge
 *     }
 * }, 4096);
 * boolean stillValid = index.isValid(result.stamp());
 * }</pre>
 *
 * <p>中文：基于 {@link SpatialView3i} 的无递归迭代广度优先连通搜索，邻接规则完全由调用方注入（支持有向与无向规则）。
 * 仅展开索引中实际存在的节点，利用路径缓存跳过空白区域；返回的 {@link RegionStamp} 会记录全部触及的有值与空白边界叶子，
 * 可通过 {@link SpatialView3i#isValid(RegionStamp)} 在 {@code O(触及叶子数)} 时间内校验缓存是否仍然有效。</p>
 */
public final class SpatialSearch3i {
    private SpatialSearch3i() {
    }

    /** Emits candidate neighbor coordinates reachable from {@code (x, y, z, value)}. */
    @FunctionalInterface
    public interface NeighborRule<V> {
        void emit(int x, int y, int z, V value, NeighborSink sink);
    }

    /** Receives candidate neighbor coordinates without object allocation. */
    @FunctionalInterface
    public interface NeighborSink {
        void accept(int x, int y, int z);
    }

    /**
     * Outcome of a traversal: discovered entries in deterministic BFS order, whether {@code maxNodes} truncated the
     * search, and the {@link RegionStamp} covering all touched leaves.
     */
    public record TraversalResult<V>(List<SpatialEntry3i<V>> entries, boolean truncated, RegionStamp stamp) {
        public TraversalResult {
            entries = Collections.unmodifiableList(entries);
            Objects.requireNonNull(stamp, "stamp");
        }

        public int size() {
            return entries.size();
        }

        public boolean isEmpty() {
            return entries.isEmpty();
        }
    }

    /** Summary returned by streaming callback traversals. */
    public record TraversalSummary(int visitedCount, boolean truncated, RegionStamp stamp) {
        public TraversalSummary {
            Objects.requireNonNull(stamp, "stamp");
        }
    }

    /** Standard 6 face-adjacent neighbors ({@code +-X, +-Y, +-Z}), guarded against 32-bit overflow. */
    public static final NeighborRule<Object> CARDINAL_6 = (x, y, z, v, sink) -> emitCardinal6(x, y, z, sink);

    /** Standard 18 face- and edge-adjacent neighbors, guarded against 32-bit overflow. */
    public static final NeighborRule<Object> EDGE_18 = (x, y, z, v, sink) -> emitEdge18(x, y, z, sink);

    /** Standard 26 face-, edge-, and corner-adjacent neighbors, guarded against 32-bit overflow. */
    public static final NeighborRule<Object> MOORE_26 = (x, y, z, v, sink) -> emitMoore26(x, y, z, sink);

    /** Emits the up to 6 face-adjacent neighbors of {@code (x, y, z)} without 32-bit wraparound. */
    public static void emitCardinal6(int x, int y, int z, NeighborSink sink) {
        if (x < Integer.MAX_VALUE) sink.accept(x + 1, y, z);
        if (x > Integer.MIN_VALUE) sink.accept(x - 1, y, z);
        if (y < Integer.MAX_VALUE) sink.accept(x, y + 1, z);
        if (y > Integer.MIN_VALUE) sink.accept(x, y - 1, z);
        if (z < Integer.MAX_VALUE) sink.accept(x, y, z + 1);
        if (z > Integer.MIN_VALUE) sink.accept(x, y, z - 1);
    }

    /** Emits the up to 18 face- and edge-adjacent neighbors of {@code (x, y, z)} without 32-bit wraparound. */
    public static void emitEdge18(int x, int y, int z, NeighborSink sink) {
        for (int dx = -1; dx <= 1; dx++) {
            if ((dx < 0 && x == Integer.MIN_VALUE) || (dx > 0 && x == Integer.MAX_VALUE)) continue;
            for (int dy = -1; dy <= 1; dy++) {
                if ((dy < 0 && y == Integer.MIN_VALUE) || (dy > 0 && y == Integer.MAX_VALUE)) continue;
                for (int dz = -1; dz <= 1; dz++) {
                    int manhattan = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                    if (manhattan == 0 || manhattan == 3) continue;
                    if ((dz < 0 && z == Integer.MIN_VALUE) || (dz > 0 && z == Integer.MAX_VALUE)) continue;
                    sink.accept(x + dx, y + dy, z + dz);
                }
            }
        }
    }

    /** Emits the up to 26 Moore neighbors of {@code (x, y, z)} without 32-bit wraparound. */
    public static void emitMoore26(int x, int y, int z, NeighborSink sink) {
        for (int dx = -1; dx <= 1; dx++) {
            if ((dx < 0 && x == Integer.MIN_VALUE) || (dx > 0 && x == Integer.MAX_VALUE)) continue;
            for (int dy = -1; dy <= 1; dy++) {
                if ((dy < 0 && y == Integer.MIN_VALUE) || (dy > 0 && y == Integer.MAX_VALUE)) continue;
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    if ((dz < 0 && z == Integer.MIN_VALUE) || (dz > 0 && z == Integer.MAX_VALUE)) continue;
                    sink.accept(x + dx, y + dy, z + dz);
                }
            }
        }
    }

    /**
     * Traverses all occupied coordinates reachable from {@code (startX, startY, startZ)} (including the start if
     * present) up to {@code maxNodes}, collecting entries in BFS order.
     */
    public static <V> TraversalResult<V> traverse(SpatialView3i<V> view, int startX, int startY, int startZ,
            NeighborRule<? super V> rule, int maxNodes) {
        List<SpatialEntry3i<V>> out = new ArrayList<>();
        TraversalSummary summary = traverse(view, startX, startY, startZ, rule, maxNodes,
                (x, y, z, v) -> out.add(new SpatialEntry3i<>(x, y, z, v)));
        return new TraversalResult<>(out, summary.truncated(), summary.stamp());
    }

    /**
     * Streaming version of {@link #traverse(SpatialView3i, int, int, int, NeighborRule, int)} that passes each
     * discovered coordinate and value directly to {@code consumer} without allocating a result list.
     */
    public static <V> TraversalSummary traverse(SpatialView3i<V> view, int startX, int startY, int startZ,
            NeighborRule<? super V> rule, int maxNodes, SpatialConsumer3i<? super V> consumer) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(consumer, "consumer");
        GridSearch.NeighborEmitter<V> emitter = new GridSearch.NeighborEmitter<>() {
            private GridSearch.CoordinateSink lastSink;
            private NeighborSink adapted;

            @Override
            public void emit(int x, int y, int z, V v, GridSearch.CoordinateSink sink) {
                if (sink != lastSink) {
                    lastSink = sink;
                    adapted = sink::accept;
                }
                rule.emit(x, y, z, v, adapted);
            }
        };
        GridSearch.Summary summary = GridSearch.traverse(view.grid, startX, startY, startZ,
                emitter, maxNodes, consumer::accept);
        return new TraversalSummary(summary.visitedCount(), summary.truncated(), new RegionStamp(summary.stamp()));
    }

    /**
     * Traverses occupied coordinates reachable from an external seed {@code (startX, startY, startZ, seedValue)} that
     * need not be present in {@code view}.
     */
    public static <V> TraversalResult<V> traverseFromSeed(SpatialView3i<V> view, int startX, int startY, int startZ,
            V seedValue, NeighborRule<? super V> rule, int maxNodes) {
        List<SpatialEntry3i<V>> out = new ArrayList<>();
        TraversalSummary summary = traverseFromSeed(view, startX, startY, startZ, seedValue, rule, maxNodes,
                (x, y, z, v) -> out.add(new SpatialEntry3i<>(x, y, z, v)));
        return new TraversalResult<>(out, summary.truncated(), summary.stamp());
    }

    /**
     * Streaming version of {@link #traverseFromSeed(SpatialView3i, int, int, int, Object, NeighborRule, int)}.
     */
    public static <V> TraversalSummary traverseFromSeed(SpatialView3i<V> view, int startX, int startY, int startZ,
            V seedValue, NeighborRule<? super V> rule, int maxNodes, SpatialConsumer3i<? super V> consumer) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(seedValue, "seedValue");
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(consumer, "consumer");
        GridSearch.NeighborEmitter<V> emitter = new GridSearch.NeighborEmitter<>() {
            private GridSearch.CoordinateSink lastSink;
            private NeighborSink adapted;

            @Override
            public void emit(int x, int y, int z, V v, GridSearch.CoordinateSink sink) {
                if (sink != lastSink) {
                    lastSink = sink;
                    adapted = sink::accept;
                }
                rule.emit(x, y, z, v, adapted);
            }
        };
        GridSearch.Summary summary = GridSearch.traverseFromSeed(view.grid, startX, startY, startZ, seedValue,
                emitter, maxNodes, consumer::accept);
        return new TraversalSummary(summary.visitedCount(), summary.truncated(), new RegionStamp(summary.stamp()));
    }
}
