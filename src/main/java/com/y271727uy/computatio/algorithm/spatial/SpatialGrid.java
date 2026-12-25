package com.y271727uy.computatio.algorithm.spatial;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

/**
 * VDB-style shallow sparse 3D integer grid tree: {@code RootTable (3-int open hash)} -> {@code InternalNode (64^3)} ->
 * {@code LeafNode (8^3 bitmask, sparse/dense adaptive)}.
 *
 * <p>Supports the full 32-bit signed {@code int} coordinate range without overflow, O(1) copy-on-write immutable
 * snapshots via globally unique epochs, local path-caching {@link Accessor}s, bitmask-accelerated box/sphere queries,
 * exact Best-First K-NN, and per-leaf revision stamps.</p>
 */
public final class SpatialGrid<V> {
    @FunctionalInterface
    public interface Visitor<V> {
        void accept(int x, int y, int z, V value);
    }

    @FunctionalInterface
    interface RevisionSource {
        long next();
    }

    public record Entry<V>(int x, int y, int z, V value) { }

    private static final AtomicLong NEXT_EPOCH = new AtomicLong(1L);
    private static final AtomicLong NEXT_REVISION = new AtomicLong(1L);
    private static final RevisionSource REVISIONS = NEXT_REVISION::getAndIncrement;

    private final boolean mutable;
    private long epoch;
    private RootTable<V> root;
    private int size;
    private long version;
    private long structureVersion;

    public SpatialGrid() {
        this.mutable = true;
        this.epoch = NEXT_EPOCH.getAndIncrement();
        this.root = new RootTable<>(this.epoch);
        this.size = 0;
        this.version = 0L;
        this.structureVersion = 0L;
    }

    private SpatialGrid(boolean mutable, long epoch, RootTable<V> root, int size, long version) {
        this.mutable = mutable;
        this.epoch = epoch;
        this.root = root;
        this.size = size;
        this.version = version;
        this.structureVersion = 0L;
    }

    public SpatialGrid<V> snapshot() {
        if (!mutable) return this;
        if (root.createdEpoch == epoch) {
            epoch = NEXT_EPOCH.getAndIncrement();
        }
        return new SpatialGrid<>(false, 0L, root, size, version);
    }

    public SpatialGrid<V> mutableCopy() {
        if (mutable && root.createdEpoch == epoch) {
            epoch = NEXT_EPOCH.getAndIncrement();
        }
        return new SpatialGrid<>(true, NEXT_EPOCH.getAndIncrement(), root, size, version);
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    public long version() {
        return version;
    }

    public Accessor<V> accessor() {
        return new Accessor<>(this);
    }

    public V get(int x, int y, int z) {
        InternalNode<V> internal = root.get(x >> InternalNode.TOTAL_SHIFT, y >> InternalNode.TOTAL_SHIFT,
                z >> InternalNode.TOTAL_SHIFT);
        if (internal == null) return null;
        LeafNode<V> leaf = internal.getChild(InternalNode.childIndex(x, y, z));
        return leaf == null ? null : leaf.get(LeafNode.localIndex(x, y, z));
    }

    public boolean contains(int x, int y, int z) {
        InternalNode<V> internal = root.get(x >> InternalNode.TOTAL_SHIFT, y >> InternalNode.TOTAL_SHIFT,
                z >> InternalNode.TOTAL_SHIFT);
        if (internal == null) return false;
        LeafNode<V> leaf = internal.getChild(InternalNode.childIndex(x, y, z));
        return leaf != null && leaf.contains(LeafNode.localIndex(x, y, z));
    }

    public long leafRevisionByTile(int leafX, int leafY, int leafZ) {
        InternalNode<V> internal = root.get(leafX >> InternalNode.SHIFT, leafY >> InternalNode.SHIFT,
                leafZ >> InternalNode.SHIFT);
        if (internal == null) return 0L;
        int childIdx = ((leafX & InternalNode.MASK) << 6)
                | ((leafY & InternalNode.MASK) << 3)
                | (leafZ & InternalNode.MASK);
        LeafNode<V> leaf = internal.getChild(childIdx);
        return leaf == null ? 0L : leaf.revision;
    }

    public boolean isValid(LeafStamp stamp) {
        Objects.requireNonNull(stamp, "stamp");
        int n = stamp.leafX.length;
        for (int i = 0; i < n; i++) {
            if (leafRevisionByTile(stamp.leafX[i], stamp.leafY[i], stamp.leafZ[i]) != stamp.revisions[i]) {
                return false;
            }
        }
        return true;
    }

    public V put(int x, int y, int z, V value) {
        Objects.requireNonNull(value, "value");
        ensureMutableRoot();
        int rx = x >> InternalNode.TOTAL_SHIFT;
        int ry = y >> InternalNode.TOTAL_SHIFT;
        int rz = z >> InternalNode.TOTAL_SHIFT;
        InternalNode<V> internal = root.get(rx, ry, rz);
        boolean structureChanged = false;
        if (internal == null) {
            internal = new InternalNode<>(epoch);
            root.put(rx, ry, rz, internal);
            structureChanged = true;
        } else if (internal.createdEpoch != epoch) {
            internal = internal.copy(epoch);
            root.put(rx, ry, rz, internal);
            structureChanged = true;
        }

        int childIdx = InternalNode.childIndex(x, y, z);
        LeafNode<V> leaf = internal.getChild(childIdx);
        long rev = NEXT_REVISION.getAndIncrement();
        if (leaf == null) {
            leaf = new LeafNode<>(epoch, rev);
            internal.putChild(childIdx, leaf);
            structureChanged = true;
        } else if (leaf.createdEpoch != epoch) {
            leaf = leaf.copy(epoch);
            internal.putChild(childIdx, leaf);
            structureChanged = true;
        }

        V prev = leaf.put(LeafNode.localIndex(x, y, z), value, rev);
        if (prev == null) {
            internal.totalPoints++;
            size++;
        }
        version++;
        if (structureChanged) structureVersion++;
        return prev;
    }

    public V remove(int x, int y, int z) {
        int rx = x >> InternalNode.TOTAL_SHIFT;
        int ry = y >> InternalNode.TOTAL_SHIFT;
        int rz = z >> InternalNode.TOTAL_SHIFT;
        InternalNode<V> existingInternal = root.get(rx, ry, rz);
        if (existingInternal == null) return null;
        int childIdx = InternalNode.childIndex(x, y, z);
        LeafNode<V> existingLeaf = existingInternal.getChild(childIdx);
        int localIdx = LeafNode.localIndex(x, y, z);
        if (existingLeaf == null || !existingLeaf.contains(localIdx)) return null;

        ensureMutableRoot();
        boolean structureChanged = false;
        InternalNode<V> internal = existingInternal;
        if (internal.createdEpoch != epoch) {
            internal = internal.copy(epoch);
            root.put(rx, ry, rz, internal);
            structureChanged = true;
        }
        LeafNode<V> leaf = existingLeaf;
        if (leaf.createdEpoch != epoch) {
            leaf = leaf.copy(epoch);
            internal.putChild(childIdx, leaf);
            structureChanged = true;
        }

        V prev = leaf.remove(localIdx, NEXT_REVISION.getAndIncrement());
        if (leaf.count == 0) {
            internal.removeChild(childIdx);
            structureChanged = true;
        }
        internal.totalPoints--;
        if (internal.childCount == 0) {
            root.remove(rx, ry, rz);
            structureChanged = true;
        }
        size--;
        version++;
        if (structureChanged) structureVersion++;
        return prev;
    }

    public int removeBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            throw new IllegalArgumentException("Invalid box bounds");
        }
        if (size == 0) return 0;

        int rxMin = minX >> InternalNode.TOTAL_SHIFT;
        int rxMax = maxX >> InternalNode.TOTAL_SHIFT;
        int ryMin = minY >> InternalNode.TOTAL_SHIFT;
        int ryMax = maxY >> InternalNode.TOTAL_SHIFT;
        int rzMin = minZ >> InternalNode.TOTAL_SHIFT;
        int rzMax = maxZ >> InternalNode.TOTAL_SHIFT;

        int removedTotal = 0;
        if (boxTileCountAtMost(rxMin, rxMax, ryMin, ryMax, rzMin, rzMax, root.size)) {
            for (int rx = rxMin; rx <= rxMax; rx++) {
                int baseX = rx << InternalNode.TOTAL_SHIFT;
                boolean fullX = minX <= baseX && maxX >= (baseX | InternalNode.SPAN_MASK);
                for (int ry = ryMin; ry <= ryMax; ry++) {
                    int baseY = ry << InternalNode.TOTAL_SHIFT;
                    boolean fullXY = fullX && minY <= baseY && maxY >= (baseY | InternalNode.SPAN_MASK);
                    for (int rz = rzMin; rz <= rzMax; rz++) {
                        InternalNode<V> internal = root.get(rx, ry, rz);
                        if (internal == null) continue;
                        int baseZ = rz << InternalNode.TOTAL_SHIFT;
                        if (fullXY && minZ <= baseZ && maxZ >= (baseZ | InternalNode.SPAN_MASK)) {
                            ensureMutableRoot();
                            root.remove(rx, ry, rz);
                            removedTotal += internal.totalPoints;
                        } else {
                            int removed = removePartialInternal(rx, ry, rz, baseX, baseY, baseZ, internal,
                                    minX, minY, minZ, maxX, maxY, maxZ);
                            removedTotal += removed;
                        }
                    }
                }
            }
        } else {
            // Collect intersecting tile coords first so backward-shift deletions / rehashes cannot disturb iteration.
            int[] hitX = null, hitY = null, hitZ = null;
            int hits = 0;
            InternalNode<V>[] nodes = root.nodes;
            for (int i = 0; i < nodes.length; i++) {
                if (nodes[i] == null) continue;
                int rx = root.keysX[i];
                if (rx < rxMin || rx > rxMax) continue;
                int ry = root.keysY[i];
                if (ry < ryMin || ry > ryMax) continue;
                int rz = root.keysZ[i];
                if (rz < rzMin || rz > rzMax) continue;
                if (hitX == null) {
                    hitX = new int[16];
                    hitY = new int[16];
                    hitZ = new int[16];
                } else if (hits == hitX.length) {
                    int next = hitX.length << 1;
                    hitX = Arrays.copyOf(hitX, next);
                    hitY = Arrays.copyOf(hitY, next);
                    hitZ = Arrays.copyOf(hitZ, next);
                }
                hitX[hits] = rx;
                hitY[hits] = ry;
                hitZ[hits] = rz;
                hits++;
            }
            for (int i = 0; i < hits; i++) {
                int rx = hitX[i], ry = hitY[i], rz = hitZ[i];
                InternalNode<V> internal = root.get(rx, ry, rz);
                if (internal == null) continue;
                int baseX = rx << InternalNode.TOTAL_SHIFT;
                int baseY = ry << InternalNode.TOTAL_SHIFT;
                int baseZ = rz << InternalNode.TOTAL_SHIFT;
                if (minX <= baseX && maxX >= (baseX | InternalNode.SPAN_MASK)
                        && minY <= baseY && maxY >= (baseY | InternalNode.SPAN_MASK)
                        && minZ <= baseZ && maxZ >= (baseZ | InternalNode.SPAN_MASK)) {
                    ensureMutableRoot();
                    root.remove(rx, ry, rz);
                    removedTotal += internal.totalPoints;
                } else {
                    removedTotal += removePartialInternal(rx, ry, rz, baseX, baseY, baseZ, internal,
                            minX, minY, minZ, maxX, maxY, maxZ);
                }
            }
        }

        if (removedTotal > 0) {
            size -= removedTotal;
            version++;
            structureVersion++;
        }
        return removedTotal;
    }

    private int removePartialInternal(int rx, int ry, int rz, int baseX, int baseY, int baseZ,
            InternalNode<V> internal, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (!hasIntersectingLeaf(internal, baseX, baseY, baseZ, minX, minY, minZ, maxX, maxY, maxZ)) {
            return 0;
        }
        ensureMutableRoot();
        if (internal.createdEpoch != epoch) {
            internal = internal.copy(epoch);
            root.put(rx, ry, rz, internal);
        }
        int removed = internal.removeBox(baseX, baseY, baseZ, minX, minY, minZ, maxX, maxY, maxZ, epoch, REVISIONS);
        if (internal.childCount == 0) {
            root.remove(rx, ry, rz);
        }
        return removed;
    }

    private static <V> boolean hasIntersectingLeaf(InternalNode<V> internal, int baseX, int baseY, int baseZ,
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        int ixMin = (Math.max(minX, baseX) >>> LeafNode.SHIFT) & InternalNode.MASK;
        int ixMax = (Math.min(maxX, baseX | InternalNode.SPAN_MASK) >>> LeafNode.SHIFT) & InternalNode.MASK;
        int iyMin = (Math.max(minY, baseY) >>> LeafNode.SHIFT) & InternalNode.MASK;
        int iyMax = (Math.min(maxY, baseY | InternalNode.SPAN_MASK) >>> LeafNode.SHIFT) & InternalNode.MASK;
        int izMin = (Math.max(minZ, baseZ) >>> LeafNode.SHIFT) & InternalNode.MASK;
        int izMax = (Math.min(maxZ, baseZ | InternalNode.SPAN_MASK) >>> LeafNode.SHIFT) & InternalNode.MASK;
        long yzMask = LeafNode.yzBoxMask(iyMin, iyMax, izMin, izMax);
        for (int ix = ixMin; ix <= ixMax; ix++) {
            if ((internal.childMask[ix] & yzMask) != 0L) return true;
        }
        return false;
    }

    public void clear() {
        if (size == 0) return;
        root = new RootTable<>(epoch);
        size = 0;
        version++;
        structureVersion++;
    }

    public void forEach(Visitor<? super V> visitor) {
        Objects.requireNonNull(visitor, "visitor");
        if (size == 0) return;
        InternalNode<V>[] nodes = root.nodes;
        for (int i = 0; i < nodes.length; i++) {
            InternalNode<V> internal = nodes[i];
            if (internal == null) continue;
            internal.forEachAll(
                    root.keysX[i] << InternalNode.TOTAL_SHIFT,
                    root.keysY[i] << InternalNode.TOTAL_SHIFT,
                    root.keysZ[i] << InternalNode.TOTAL_SHIFT,
                    visitor);
        }
    }

    public void forEachInBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, Visitor<? super V> visitor) {
        Objects.requireNonNull(visitor, "visitor");
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            throw new IllegalArgumentException("Invalid box bounds");
        }
        if (size == 0) return;

        int rxMin = minX >> InternalNode.TOTAL_SHIFT;
        int rxMax = maxX >> InternalNode.TOTAL_SHIFT;
        int ryMin = minY >> InternalNode.TOTAL_SHIFT;
        int ryMax = maxY >> InternalNode.TOTAL_SHIFT;
        int rzMin = minZ >> InternalNode.TOTAL_SHIFT;
        int rzMax = maxZ >> InternalNode.TOTAL_SHIFT;

        if (boxTileCountAtMost(rxMin, rxMax, ryMin, ryMax, rzMin, rzMax, root.size)) {
            for (int rx = rxMin; rx <= rxMax; rx++) {
                int baseX = rx << InternalNode.TOTAL_SHIFT;
                for (int ry = ryMin; ry <= ryMax; ry++) {
                    int baseY = ry << InternalNode.TOTAL_SHIFT;
                    for (int rz = rzMin; rz <= rzMax; rz++) {
                        InternalNode<V> internal = root.get(rx, ry, rz);
                        if (internal != null) {
                            internal.forEachInBox(baseX, baseY, rz << InternalNode.TOTAL_SHIFT,
                                    minX, minY, minZ, maxX, maxY, maxZ, visitor);
                        }
                    }
                }
            }
        } else {
            InternalNode<V>[] nodes = root.nodes;
            for (int i = 0; i < nodes.length; i++) {
                InternalNode<V> internal = nodes[i];
                if (internal == null) continue;
                int rx = root.keysX[i];
                if (rx < rxMin || rx > rxMax) continue;
                int ry = root.keysY[i];
                if (ry < ryMin || ry > ryMax) continue;
                int rz = root.keysZ[i];
                if (rz < rzMin || rz > rzMax) continue;
                internal.forEachInBox(
                        rx << InternalNode.TOTAL_SHIFT,
                        ry << InternalNode.TOTAL_SHIFT,
                        rz << InternalNode.TOTAL_SHIFT,
                        minX, minY, minZ, maxX, maxY, maxZ, visitor);
            }
        }
    }

    public void forEachWithinRadius(int cx, int cy, int cz, double radius, Visitor<? super V> visitor) {
        Objects.requireNonNull(visitor, "visitor");
        if (Double.isNaN(radius) || radius < 0.0) {
            throw new IllegalArgumentException("Radius must be non-negative: " + radius);
        }
        if (size == 0) return;
        if (radius == 0.0) {
            V v = get(cx, cy, cz);
            if (v != null) visitor.accept(cx, cy, cz, v);
            return;
        }
        if (Double.isInfinite(radius)) {
            forEach(visitor);
            return;
        }

        long rCeil = radius >= 4_294_967_296.0 ? 4_294_967_296L : (long) Math.ceil(radius);
        int minX = ExactDistSq.clampSub(cx, rCeil);
        int maxX = ExactDistSq.clampAdd(cx, rCeil);
        int minY = ExactDistSq.clampSub(cy, rCeil);
        int maxY = ExactDistSq.clampAdd(cy, rCeil);
        int minZ = ExactDistSq.clampSub(cz, rCeil);
        int maxZ = ExactDistSq.clampAdd(cz, rCeil);

        ExactDistSq.Value dist = new ExactDistSq.Value();
        int rxMin = minX >> InternalNode.TOTAL_SHIFT;
        int rxMax = maxX >> InternalNode.TOTAL_SHIFT;
        int ryMin = minY >> InternalNode.TOTAL_SHIFT;
        int ryMax = maxY >> InternalNode.TOTAL_SHIFT;
        int rzMin = minZ >> InternalNode.TOTAL_SHIFT;
        int rzMax = maxZ >> InternalNode.TOTAL_SHIFT;

        if (boxTileCountAtMost(rxMin, rxMax, ryMin, ryMax, rzMin, rzMax, root.size)) {
            for (int rx = rxMin; rx <= rxMax; rx++) {
                int baseX = rx << InternalNode.TOTAL_SHIFT;
                for (int ry = ryMin; ry <= ryMax; ry++) {
                    int baseY = ry << InternalNode.TOTAL_SHIFT;
                    for (int rz = rzMin; rz <= rzMax; rz++) {
                        InternalNode<V> internal = root.get(rx, ry, rz);
                        if (internal != null) {
                            visitInternalInSphere(internal, baseX, baseY, rz << InternalNode.TOTAL_SHIFT,
                                    cx, cy, cz, radius, minX, minY, minZ, maxX, maxY, maxZ, dist, visitor);
                        }
                    }
                }
            }
        } else {
            InternalNode<V>[] nodes = root.nodes;
            for (int i = 0; i < nodes.length; i++) {
                InternalNode<V> internal = nodes[i];
                if (internal == null) continue;
                int rx = root.keysX[i];
                if (rx < rxMin || rx > rxMax) continue;
                int ry = root.keysY[i];
                if (ry < ryMin || ry > ryMax) continue;
                int rz = root.keysZ[i];
                if (rz < rzMin || rz > rzMax) continue;
                visitInternalInSphere(internal,
                        rx << InternalNode.TOTAL_SHIFT,
                        ry << InternalNode.TOTAL_SHIFT,
                        rz << InternalNode.TOTAL_SHIFT,
                        cx, cy, cz, radius, minX, minY, minZ, maxX, maxY, maxZ, dist, visitor);
            }
        }
    }

    private void visitInternalInSphere(InternalNode<V> internal, int baseX, int baseY, int baseZ,
            int cx, int cy, int cz, double radius,
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
            ExactDistSq.Value dist, Visitor<? super V> visitor) {
        ExactDistSq.pointToBox(cx, cy, cz, baseX, baseY, baseZ,
                baseX | InternalNode.SPAN_MASK, baseY | InternalNode.SPAN_MASK, baseZ | InternalNode.SPAN_MASK, dist);
        if (ExactDistSq.exceedsRadius(dist.carry, dist.low, radius)) return;

        int ixMin = (Math.max(minX, baseX) >>> LeafNode.SHIFT) & InternalNode.MASK;
        int ixMax = (Math.min(maxX, baseX | InternalNode.SPAN_MASK) >>> LeafNode.SHIFT) & InternalNode.MASK;
        int iyMin = (Math.max(minY, baseY) >>> LeafNode.SHIFT) & InternalNode.MASK;
        int iyMax = (Math.min(maxY, baseY | InternalNode.SPAN_MASK) >>> LeafNode.SHIFT) & InternalNode.MASK;
        int izMin = (Math.max(minZ, baseZ) >>> LeafNode.SHIFT) & InternalNode.MASK;
        int izMax = (Math.min(maxZ, baseZ | InternalNode.SPAN_MASK) >>> LeafNode.SHIFT) & InternalNode.MASK;
        long yzMask = LeafNode.yzBoxMask(iyMin, iyMax, izMin, izMax);

        int wordOffset = 0;
        boolean dense = internal.isDense();
        if (!dense) {
            for (int ix = 0; ix < ixMin; ix++) wordOffset += Long.bitCount(internal.childMask[ix]);
        }
        for (int ix = ixMin; ix <= ixMax; ix++) {
            long word = internal.childMask[ix];
            if (word == 0L) continue;
            long hit = word & yzMask;
            if (hit != 0L) {
                int leafBaseX = baseX | (ix << LeafNode.SHIFT);
                int lxMin = Math.max(minX, leafBaseX) & LeafNode.MASK;
                int lxMax = Math.min(maxX, leafBaseX | LeafNode.MASK) & LeafNode.MASK;
                while (hit != 0L) {
                    int b = Long.numberOfTrailingZeros(hit);
                    hit &= hit - 1L;
                    int leafBaseY = baseY | ((b >>> 3) << LeafNode.SHIFT);
                    int leafBaseZ = baseZ | ((b & 7) << LeafNode.SHIFT);
                    ExactDistSq.pointToBox(cx, cy, cz, leafBaseX, leafBaseY, leafBaseZ,
                            leafBaseX | LeafNode.MASK, leafBaseY | LeafNode.MASK, leafBaseZ | LeafNode.MASK, dist);
                    if (ExactDistSq.exceedsRadius(dist.carry, dist.low, radius)) continue;

                    LeafNode<V> leaf = dense
                            ? internal.children[(ix << 6) | b]
                            : internal.children[wordOffset + Long.bitCount(word & ((1L << b) - 1L))];
                    leaf.forEachLocalBox(
                            leafBaseX, leafBaseY, leafBaseZ,
                            lxMin, lxMax,
                            Math.max(minY, leafBaseY) & LeafNode.MASK,
                            Math.min(maxY, leafBaseY | LeafNode.MASK) & LeafNode.MASK,
                            Math.max(minZ, leafBaseZ) & LeafNode.MASK,
                            Math.min(maxZ, leafBaseZ | LeafNode.MASK) & LeafNode.MASK,
                            (x, y, z, v) -> {
                                ExactDistSq.pointToPoint(cx, cy, cz, x, y, z, dist);
                                if (ExactDistSq.withinRadius(dist.carry, dist.low, radius)) {
                                    visitor.accept(x, y, z, v);
                                }
                            });
                }
            }
            if (!dense) wordOffset += Long.bitCount(word);
        }
    }

    /**
     * Exact Best-First K-NN with deterministic tie-breaking by {@code (exactDistSq, x, y, z)}.
     */
    public List<Entry<V>> kNearest(int cx, int cy, int cz, int k, double maxRadius, Predicate<? super V> filter) {
        if (k < 0) throw new IllegalArgumentException("k must be non-negative: " + k);
        if (Double.isNaN(maxRadius) || maxRadius < 0.0) {
            throw new IllegalArgumentException("maxRadius must be non-negative: " + maxRadius);
        }
        if (k == 0 || size == 0) return List.of();
        if (maxRadius == 0.0) {
            V v = get(cx, cy, cz);
            if (v != null && (filter == null || filter.test(v))) {
                return List.of(new Entry<>(cx, cy, cz, v));
            }
            return List.of();
        }

        NodeMinHeap nodeHeap = new NodeMinHeap(Math.min(Math.max(32, root.size), 1 << 20));
        ExactDistSq.Value dist = new ExactDistSq.Value();

        if (!Double.isInfinite(maxRadius)) {
            long rCeil = maxRadius >= 4_294_967_296.0 ? 4_294_967_296L : (long) Math.ceil(maxRadius);
            int minX = ExactDistSq.clampSub(cx, rCeil);
            int maxX = ExactDistSq.clampAdd(cx, rCeil);
            int minY = ExactDistSq.clampSub(cy, rCeil);
            int maxY = ExactDistSq.clampAdd(cy, rCeil);
            int minZ = ExactDistSq.clampSub(cz, rCeil);
            int maxZ = ExactDistSq.clampAdd(cz, rCeil);
            int rxMin = minX >> InternalNode.TOTAL_SHIFT;
            int rxMax = maxX >> InternalNode.TOTAL_SHIFT;
            int ryMin = minY >> InternalNode.TOTAL_SHIFT;
            int ryMax = maxY >> InternalNode.TOTAL_SHIFT;
            int rzMin = minZ >> InternalNode.TOTAL_SHIFT;
            int rzMax = maxZ >> InternalNode.TOTAL_SHIFT;

            if (boxTileCountAtMost(rxMin, rxMax, ryMin, ryMax, rzMin, rzMax, root.size)) {
                for (int rx = rxMin; rx <= rxMax; rx++) {
                    int baseX = rx << InternalNode.TOTAL_SHIFT;
                    for (int ry = ryMin; ry <= ryMax; ry++) {
                        int baseY = ry << InternalNode.TOTAL_SHIFT;
                        for (int rz = rzMin; rz <= rzMax; rz++) {
                            InternalNode<V> internal = root.get(rx, ry, rz);
                            if (internal == null) continue;
                            int baseZ = rz << InternalNode.TOTAL_SHIFT;
                            ExactDistSq.pointToBox(cx, cy, cz, baseX, baseY, baseZ,
                                    baseX | InternalNode.SPAN_MASK, baseY | InternalNode.SPAN_MASK,
                                    baseZ | InternalNode.SPAN_MASK, dist);
                            if (!ExactDistSq.exceedsRadius(dist.carry, dist.low, maxRadius)) {
                                nodeHeap.appendUnordered(dist.carry, dist.low, baseX, baseY, baseZ, internal);
                            }
                        }
                    }
                }
                nodeHeap.heapify();
            } else {
                seedAllInternals(cx, cy, cz, maxRadius, dist, nodeHeap);
            }
        } else {
            seedAllInternals(cx, cy, cz, maxRadius, dist, nodeHeap);
        }

        if (nodeHeap.isEmpty()) return List.of();

        CandidateMaxHeap<V> best = new CandidateMaxHeap<>(k);
        while (!nodeHeap.isEmpty()) {
            if (best.isFull() && ExactDistSq.compare(
                    nodeHeap.peekCarry(), nodeHeap.peekLow(), best.worstCarry(), best.worstLow()) > 0) {
                break;
            }
            int baseX = nodeHeap.peekX();
            int baseY = nodeHeap.peekY();
            int baseZ = nodeHeap.peekZ();
            Object node = nodeHeap.popNode();

            if (node instanceof InternalNode<?> rawInternal) {
                @SuppressWarnings("unchecked")
                InternalNode<V> internal = (InternalNode<V>) rawInternal;
                boolean dense = internal.isDense();
                int slot = 0;
                for (int ix = 0; ix < InternalNode.DIM; ix++) {
                    long word = internal.childMask[ix];
                    if (word == 0L) continue;
                    int leafBaseX = baseX | (ix << LeafNode.SHIFT);
                    int base = ix << 6;
                    while (word != 0L) {
                        int b = Long.numberOfTrailingZeros(word);
                        word &= word - 1L;
                        LeafNode<V> leaf = dense ? internal.children[base | b] : internal.children[slot++];
                        int leafBaseY = baseY | ((b >>> 3) << LeafNode.SHIFT);
                        int leafBaseZ = baseZ | ((b & 7) << LeafNode.SHIFT);
                        ExactDistSq.pointToBox(cx, cy, cz, leafBaseX, leafBaseY, leafBaseZ,
                                leafBaseX | LeafNode.MASK, leafBaseY | LeafNode.MASK, leafBaseZ | LeafNode.MASK, dist);
                        if (ExactDistSq.exceedsRadius(dist.carry, dist.low, maxRadius)) continue;
                        if (best.isFull() && ExactDistSq.compare(
                                dist.carry, dist.low, best.worstCarry(), best.worstLow()) > 0) {
                            continue;
                        }
                        nodeHeap.push(dist.carry, dist.low, leafBaseX, leafBaseY, leafBaseZ, leaf);
                    }
                }
            } else {
                @SuppressWarnings("unchecked")
                LeafNode<V> leaf = (LeafNode<V>) node;
                leaf.forEachAll(baseX, baseY, baseZ, (x, y, z, v) -> {
                    if (filter != null && !filter.test(v)) return;
                    ExactDistSq.pointToPoint(cx, cy, cz, x, y, z, dist);
                    if (!ExactDistSq.withinRadius(dist.carry, dist.low, maxRadius)) return;
                    best.offer(dist.carry, dist.low, x, y, z, v);
                });
            }
        }

        return best.toSortedList();
    }

    private void seedAllInternals(int cx, int cy, int cz, double maxRadius,
            ExactDistSq.Value dist, NodeMinHeap nodeHeap) {
        InternalNode<V>[] nodes = root.nodes;
        int[] kx = root.keysX, ky = root.keysY, kz = root.keysZ;
        boolean unbounded = Double.isInfinite(maxRadius);
        for (int i = 0; i < nodes.length; i++) {
            InternalNode<V> internal = nodes[i];
            if (internal == null) continue;
            int baseX = kx[i] << InternalNode.TOTAL_SHIFT;
            int baseY = ky[i] << InternalNode.TOTAL_SHIFT;
            int baseZ = kz[i] << InternalNode.TOTAL_SHIFT;
            ExactDistSq.pointToBox(cx, cy, cz, baseX, baseY, baseZ,
                    baseX | InternalNode.SPAN_MASK, baseY | InternalNode.SPAN_MASK, baseZ | InternalNode.SPAN_MASK,
                    dist);
            if (unbounded || !ExactDistSq.exceedsRadius(dist.carry, dist.low, maxRadius)) {
                nodeHeap.appendUnordered(dist.carry, dist.low, baseX, baseY, baseZ, internal);
            }
        }
        nodeHeap.heapify();
    }

    private void ensureMutableRoot() {
        if (!mutable) throw new IllegalStateException("Cannot mutate an immutable snapshot");
        if (root.createdEpoch != epoch) {
            root = root.copy(epoch);
            structureVersion++;
        }
    }

    private static boolean boxTileCountAtMost(int rxMin, int rxMax, int ryMin, int ryMax, int rzMin, int rzMax,
            int limit) {
        long sx = (long) rxMax - (long) rxMin + 1L;
        if (sx > limit) return false;
        long sy = (long) ryMax - (long) ryMin + 1L;
        if (sy > limit) return false;
        long sxy = sx * sy;
        if (sxy > limit) return false;
        long sz = (long) rzMax - (long) rzMin + 1L;
        return sz <= limit && sxy * sz <= limit;
    }

    /**
     * Local path-caching cursor for clustered point lookups and neighbor probes. Uses an 8-slot parity direct-mapped
     * cache {@code ((tx & 1) << 2) | ((ty & 1) << 1) | (tz & 1)} at both internal and leaf levels so probes crossing
     * any axis boundary (e.g. {@code y = 0} vs {@code y = -1}) never ping-pong evict each other. Not thread-safe;
     * automatically refreshes whenever its bound grid structurally mutates.
     */
    public static final class Accessor<V> {
        private final SpatialGrid<V> grid;
        private long cachedStructureVersion = Long.MIN_VALUE;
        private int internalValidMask;
        private final int[] internalX = new int[8];
        private final int[] internalY = new int[8];
        private final int[] internalZ = new int[8];
        @SuppressWarnings("unchecked")
        private final InternalNode<V>[] internalNodes = (InternalNode<V>[]) new InternalNode<?>[8];
        private int leafValidMask;
        private final int[] leafX = new int[8];
        private final int[] leafY = new int[8];
        private final int[] leafZ = new int[8];
        @SuppressWarnings("unchecked")
        private final LeafNode<V>[] leafNodes = (LeafNode<V>[]) new LeafNode<?>[8];

        Accessor(SpatialGrid<V> grid) {
            this.grid = grid;
        }

        public V get(int x, int y, int z) {
            LeafNode<V> node = resolveLeaf(x >> LeafNode.SHIFT, y >> LeafNode.SHIFT, z >> LeafNode.SHIFT);
            return node == null ? null : node.get(LeafNode.localIndex(x, y, z));
        }

        public boolean contains(int x, int y, int z) {
            LeafNode<V> node = resolveLeaf(x >> LeafNode.SHIFT, y >> LeafNode.SHIFT, z >> LeafNode.SHIFT);
            return node != null && node.contains(LeafNode.localIndex(x, y, z));
        }

        public long leafRevision(int x, int y, int z) {
            LeafNode<V> node = resolveLeaf(x >> LeafNode.SHIFT, y >> LeafNode.SHIFT, z >> LeafNode.SHIFT);
            return node == null ? 0L : node.revision;
        }

        /** Resolves the leaf at tile coordinates {@code (lx, ly, lz)}, caching both present and absent leaves. */
        LeafNode<V> resolveLeaf(int lx, int ly, int lz) {
            long sv = grid.structureVersion;
            if (sv != cachedStructureVersion) {
                cachedStructureVersion = sv;
                internalValidMask = 0;
                leafValidMask = 0;
            }
            int lSlot = ((lx & 1) << 2) | ((ly & 1) << 1) | (lz & 1);
            int lBit = 1 << lSlot;
            if ((leafValidMask & lBit) != 0
                    && leafX[lSlot] == lx && leafY[lSlot] == ly && leafZ[lSlot] == lz) {
                return leafNodes[lSlot];
            }
            int rx = lx >> InternalNode.SHIFT;
            int ry = ly >> InternalNode.SHIFT;
            int rz = lz >> InternalNode.SHIFT;
            int iSlot = ((rx & 1) << 2) | ((ry & 1) << 1) | (rz & 1);
            int iBit = 1 << iSlot;
            InternalNode<V> in;
            if ((internalValidMask & iBit) != 0
                    && internalX[iSlot] == rx && internalY[iSlot] == ry && internalZ[iSlot] == rz) {
                in = internalNodes[iSlot];
            } else {
                in = grid.root.get(rx, ry, rz);
                internalValidMask |= iBit;
                internalX[iSlot] = rx;
                internalY[iSlot] = ry;
                internalZ[iSlot] = rz;
                internalNodes[iSlot] = in;
            }
            LeafNode<V> found = in == null ? null : in.getChild(
                    ((lx & InternalNode.MASK) << 6) | ((ly & InternalNode.MASK) << 3) | (lz & InternalNode.MASK));
            leafValidMask |= lBit;
            leafX[lSlot] = lx;
            leafY[lSlot] = ly;
            leafZ[lSlot] = lz;
            leafNodes[lSlot] = found;
            return found;
        }
    }

    /** Primitive binary min-heap of tree nodes ordered by exact lower-bound squared distance. */
    private static final class NodeMinHeap {
        private int[] carries;
        private long[] lows;
        private int[] xs;
        private int[] ys;
        private int[] zs;
        private Object[] nodes;
        private int size;

        NodeMinHeap(int initialCapacity) {
            int cap = Math.max(32, initialCapacity);
            this.carries = new int[cap];
            this.lows = new long[cap];
            this.xs = new int[cap];
            this.ys = new int[cap];
            this.zs = new int[cap];
            this.nodes = new Object[cap];
        }

        boolean isEmpty() { return size == 0; }
        int peekCarry() { return carries[0]; }
        long peekLow() { return lows[0]; }
        int peekX() { return xs[0]; }
        int peekY() { return ys[0]; }
        int peekZ() { return zs[0]; }

        void appendUnordered(int carry, long low, int x, int y, int z, Object node) {
            if (size == carries.length) grow();
            int i = size++;
            carries[i] = carry;
            lows[i] = low;
            xs[i] = x;
            ys[i] = y;
            zs[i] = z;
            nodes[i] = node;
        }

        void heapify() {
            for (int i = (size >>> 1) - 1; i >= 0; i--) {
                siftDown(i, carries[i], lows[i], xs[i], ys[i], zs[i], nodes[i]);
            }
        }

        void push(int carry, long low, int x, int y, int z, Object node) {
            if (size == carries.length) grow();
            int i = size++;
            while (i > 0) {
                int p = (i - 1) >>> 1;
                if (ExactDistSq.compare(carry, low, carries[p], lows[p]) >= 0) break;
                carries[i] = carries[p];
                lows[i] = lows[p];
                xs[i] = xs[p];
                ys[i] = ys[p];
                zs[i] = zs[p];
                nodes[i] = nodes[p];
                i = p;
            }
            carries[i] = carry;
            lows[i] = low;
            xs[i] = x;
            ys[i] = y;
            zs[i] = z;
            nodes[i] = node;
        }

        Object popNode() {
            Object top = nodes[0];
            int last = --size;
            if (last > 0) {
                siftDown(0, carries[last], lows[last], xs[last], ys[last], zs[last], nodes[last]);
            }
            nodes[last] = null;
            return top;
        }

        private void siftDown(int i, int carry, long low, int x, int y, int z, Object node) {
            int half = size >>> 1;
            while (i < half) {
                int child = (i << 1) + 1;
                int right = child + 1;
                if (right < size && ExactDistSq.compare(
                        carries[right], lows[right], carries[child], lows[child]) < 0) {
                    child = right;
                }
                if (ExactDistSq.compare(carry, low, carries[child], lows[child]) <= 0) break;
                carries[i] = carries[child];
                lows[i] = lows[child];
                xs[i] = xs[child];
                ys[i] = ys[child];
                zs[i] = zs[child];
                nodes[i] = nodes[child];
                i = child;
            }
            carries[i] = carry;
            lows[i] = low;
            xs[i] = x;
            ys[i] = y;
            zs[i] = z;
            nodes[i] = node;
        }

        private void grow() {
            int next = carries.length << 1;
            carries = Arrays.copyOf(carries, next);
            lows = Arrays.copyOf(lows, next);
            xs = Arrays.copyOf(xs, next);
            ys = Arrays.copyOf(ys, next);
            zs = Arrays.copyOf(zs, next);
            nodes = Arrays.copyOf(nodes, next);
        }
    }

    /** Bounded max-heap holding the {@code k} closest entries ordered by {@code (exactDistSq, x, y, z)}. */
    private static final class CandidateMaxHeap<V> {
        private final int limit;
        private int[] carries;
        private long[] lows;
        private int[] xs;
        private int[] ys;
        private int[] zs;
        private Object[] values;
        private int size;

        CandidateMaxHeap(int limit) {
            this.limit = limit;
            int cap = Math.min(limit, 32);
            this.carries = new int[cap];
            this.lows = new long[cap];
            this.xs = new int[cap];
            this.ys = new int[cap];
            this.zs = new int[cap];
            this.values = new Object[cap];
        }

        boolean isFull() { return size == limit; }
        int worstCarry() { return carries[0]; }
        long worstLow() { return lows[0]; }

        void offer(int carry, long low, int x, int y, int z, V value) {
            if (size < limit) {
                if (size == carries.length) grow();
                siftUp(size++, carry, low, x, y, z, value);
            } else if (compareCandidate(carry, low, x, y, z, carries[0], lows[0], xs[0], ys[0], zs[0]) < 0) {
                siftDown(0, carry, low, x, y, z, value);
            }
        }

        @SuppressWarnings("unchecked")
        List<Entry<V>> toSortedList() {
            if (size == 0) return List.of();
            @SuppressWarnings("unchecked")
            Entry<V>[] out = (Entry<V>[]) new Entry<?>[size];
            for (int i = size - 1; i >= 0; i--) {
                out[i] = new Entry<>(xs[0], ys[0], zs[0], (V) values[0]);
                int last = --size;
                if (last > 0) {
                    siftDown(0, carries[last], lows[last], xs[last], ys[last], zs[last], values[last]);
                }
                values[last] = null;
            }
            return List.of(out);
        }

        private static int compareCandidate(int cA, long lA, int xA, int yA, int zA,
                int cB, long lB, int xB, int yB, int zB) {
            int cmp = ExactDistSq.compare(cA, lA, cB, lB);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(xA, xB);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(yA, yB);
            if (cmp != 0) return cmp;
            return Integer.compare(zA, zB);
        }

        private void siftUp(int i, int carry, long low, int x, int y, int z, Object value) {
            while (i > 0) {
                int p = (i - 1) >>> 1;
                if (compareCandidate(carry, low, x, y, z, carries[p], lows[p], xs[p], ys[p], zs[p]) <= 0) break;
                carries[i] = carries[p];
                lows[i] = lows[p];
                xs[i] = xs[p];
                ys[i] = ys[p];
                zs[i] = zs[p];
                values[i] = values[p];
                i = p;
            }
            carries[i] = carry;
            lows[i] = low;
            xs[i] = x;
            ys[i] = y;
            zs[i] = z;
            values[i] = value;
        }

        private void siftDown(int i, int carry, long low, int x, int y, int z, Object value) {
            int half = size >>> 1;
            while (i < half) {
                int child = (i << 1) + 1;
                int right = child + 1;
                if (right < size && compareCandidate(
                        carries[right], lows[right], xs[right], ys[right], zs[right],
                        carries[child], lows[child], xs[child], ys[child], zs[child]) > 0) {
                    child = right;
                }
                if (compareCandidate(carry, low, x, y, z,
                        carries[child], lows[child], xs[child], ys[child], zs[child]) >= 0) {
                    break;
                }
                carries[i] = carries[child];
                lows[i] = lows[child];
                xs[i] = xs[child];
                ys[i] = ys[child];
                zs[i] = zs[child];
                values[i] = values[child];
                i = child;
            }
            carries[i] = carry;
            lows[i] = low;
            xs[i] = x;
            ys[i] = y;
            zs[i] = z;
            values[i] = value;
        }

        private void grow() {
            int next = Math.min(limit, carries.length << 1);
            carries = Arrays.copyOf(carries, next);
            lows = Arrays.copyOf(lows, next);
            xs = Arrays.copyOf(xs, next);
            ys = Arrays.copyOf(ys, next);
            zs = Arrays.copyOf(zs, next);
            values = Arrays.copyOf(values, next);
        }
    }
}
