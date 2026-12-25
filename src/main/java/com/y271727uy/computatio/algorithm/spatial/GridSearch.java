package com.y271727uy.computatio.algorithm.spatial;

import com.y271727uy.computatio.algorithm.spatial.IntTripleCollections.LeafStampBuilder;
import com.y271727uy.computatio.algorithm.spatial.IntTripleCollections.TripleQueue;
import com.y271727uy.computatio.algorithm.spatial.IntTripleCollections.TripleSet;

import java.util.Objects;

/**
 * Iterative, zero-recursion, zero-boxing breadth-first search on a {@link SpatialGrid} using a caller-supplied
 * neighbor expansion rule (directed or undirected). Records every probed leaf (including empty boundary leaves) into a
 * {@link LeafStamp} so callers can validate cached reachability results in {@code O(touched leaves)}.
 */
public final class GridSearch {
    @FunctionalInterface
    public interface NeighborEmitter<V> {
        void emit(int x, int y, int z, V value, CoordinateSink sink);
    }

    @FunctionalInterface
    public interface CoordinateSink {
        void accept(int x, int y, int z);
    }

    public record Summary(int visitedCount, boolean truncated, LeafStamp stamp) { }

    private GridSearch() {
    }

    /**
     * Starts at {@code (startX, startY, startZ)}. If that coordinate is present in {@code grid}, visits it and expands
     * reachable occupied coordinates up to {@code maxNodes}. If absent, visits nothing and stamps the starting leaf.
     */
    public static <V> Summary traverse(SpatialGrid<V> grid, int startX, int startY, int startZ,
            NeighborEmitter<? super V> rule, int maxNodes, SpatialGrid.Visitor<? super V> visitor) {
        Objects.requireNonNull(grid, "grid");
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(visitor, "visitor");
        if (maxNodes < 0) throw new IllegalArgumentException("maxNodes must be non-negative: " + maxNodes);

        SpatialGrid.Accessor<V> accessor = grid.accessor();
        LeafStampBuilder stampBuilder = new LeafStampBuilder();

        int startLx = startX >> LeafNode.SHIFT;
        int startLy = startY >> LeafNode.SHIFT;
        int startLz = startZ >> LeafNode.SHIFT;
        LeafNode<V> startLeaf = accessor.resolveLeaf(startLx, startLy, startLz);
        stampBuilder.record(startLx, startLy, startLz, startLeaf == null ? 0L : startLeaf.revision);
        V startValue = startLeaf == null ? null : startLeaf.get(LeafNode.localIndex(startX, startY, startZ));
        if (startValue == null) {
            return new Summary(0, false, stampBuilder.build());
        }
        if (maxNodes == 0) {
            return new Summary(0, true, stampBuilder.build());
        }

        return runBfs(accessor, stampBuilder, startX, startY, startZ, startValue, true, rule, maxNodes, visitor);
    }

    /**
     * Expands neighbors from {@code (startX, startY, startZ)} using {@code seedValue} even if the seed coordinate is
     * not itself stored in {@code grid}. Occupied neighbors discovered in {@code grid} are visited and expanded up to
     * {@code maxNodes}.
     */
    public static <V> Summary traverseFromSeed(SpatialGrid<V> grid, int startX, int startY, int startZ,
            V seedValue, NeighborEmitter<? super V> rule, int maxNodes, SpatialGrid.Visitor<? super V> visitor) {
        Objects.requireNonNull(grid, "grid");
        Objects.requireNonNull(seedValue, "seedValue");
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(visitor, "visitor");
        if (maxNodes < 0) throw new IllegalArgumentException("maxNodes must be non-negative: " + maxNodes);

        SpatialGrid.Accessor<V> accessor = grid.accessor();
        LeafStampBuilder stampBuilder = new LeafStampBuilder();
        return runBfs(accessor, stampBuilder, startX, startY, startZ, seedValue, false, rule, maxNodes, visitor);
    }

    private static <V> Summary runBfs(SpatialGrid.Accessor<V> accessor, LeafStampBuilder stampBuilder,
            int startX, int startY, int startZ, V startValue, boolean visitStart,
            NeighborEmitter<? super V> rule, int maxNodes, SpatialGrid.Visitor<? super V> visitor) {
        int initCap = Math.min(256, Math.max(32, maxNodes));
        TripleSet seen = new TripleSet(initCap);
        TripleQueue<V> queue = new TripleQueue<>(Math.min(128, Math.max(32, maxNodes)));
        seen.add(startX, startY, startZ);

        final int[] visited = {0};
        final boolean[] truncated = {false};

        CoordinateSink sink = (nx, ny, nz) -> {
            if (truncated[0]) return;
            // Fast path: check occupancy before inserting into seen!
            // Empty coordinates are never pushed to queue and never re-emitted into the queue,
            // wait: checking leaf occupancy first avoids inserting thousands of empty boundary air cells into TripleSet!
            int lx = nx >> LeafNode.SHIFT;
            int ly = ny >> LeafNode.SHIFT;
            int lz = nz >> LeafNode.SHIFT;
            LeafNode<V> leaf = accessor.resolveLeaf(lx, ly, lz);
            stampBuilder.record(lx, ly, lz, leaf == null ? 0L : leaf.revision);
            if (leaf == null) return;
            int localIdx = LeafNode.localIndex(nx, ny, nz);
            if (!leaf.contains(localIdx)) return;
            if (!seen.add(nx, ny, nz)) return;
            if (visited[0] >= maxNodes) {
                truncated[0] = true;
                return;
            }
            V nv = leaf.get(localIdx);
            visited[0]++;
            visitor.accept(nx, ny, nz, nv);
            queue.push(nx, ny, nz, nv);
        };

        if (visitStart) {
            visited[0] = 1;
            visitor.accept(startX, startY, startZ, startValue);
        }
        rule.emit(startX, startY, startZ, startValue, sink);

        while (!queue.isEmpty() && !truncated[0]) {
            int cx = queue.headX();
            int cy = queue.headY();
            int cz = queue.headZ();
            V cv = queue.headValue();
            queue.pop();
            rule.emit(cx, cy, cz, cv, sink);
        }

        return new Summary(visited[0], truncated[0], stampBuilder.build());
    }
}
