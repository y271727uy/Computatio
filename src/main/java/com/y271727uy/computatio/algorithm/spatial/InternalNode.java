package com.y271727uy.computatio.algorithm.spatial;

import java.util.Arrays;

/**
 * 8x8x8 internal node holding up to 512 {@link LeafNode} children (covering a 64x64x64 coordinate cube). Uses the same
 * 64-byte {@code long[8]} occupancy bitmask and sparse/dense adaptive child storage as {@link LeafNode}.
 */
final class InternalNode<V> {
    static final int SHIFT = 3;
    static final int TOTAL_SHIFT = SHIFT + LeafNode.SHIFT;  // 6 (64 units per axis)
    static final int DIM = 1 << SHIFT;                      // 8
    static final int MASK = DIM - 1;                        // 7
    static final int SPAN = 1 << TOTAL_SHIFT;               // 64
    static final int SPAN_MASK = SPAN - 1;                  // 63
    static final int SIZE = DIM * DIM * DIM;                // 512
    private static final int PROMOTE_THRESHOLD = 64;
    private static final int DEMOTE_THRESHOLD = 32;

    final long createdEpoch;
    final long[] childMask;
    LeafNode<V>[] children;
    int childCount;
    int totalPoints;

    @SuppressWarnings("unchecked")
    InternalNode(long createdEpoch) {
        this.createdEpoch = createdEpoch;
        this.childMask = new long[DIM];
        this.children = (LeafNode<V>[]) new LeafNode<?>[4];
    }

    private InternalNode(long createdEpoch, long[] childMask, LeafNode<V>[] children,
            int childCount, int totalPoints) {
        this.createdEpoch = createdEpoch;
        this.childMask = childMask;
        this.children = children;
        this.childCount = childCount;
        this.totalPoints = totalPoints;
    }

    InternalNode<V> copy(long newEpoch) {
        return new InternalNode<>(newEpoch, childMask.clone(), children.clone(), childCount, totalPoints);
    }

    static int childIndex(int x, int y, int z) {
        return (((x >>> LeafNode.SHIFT) & MASK) << 6)
                | (((y >>> LeafNode.SHIFT) & MASK) << 3)
                | ((z >>> LeafNode.SHIFT) & MASK);
    }

    boolean isDense() {
        return children.length == SIZE;
    }

    LeafNode<V> getChild(int idx) {
        if (((childMask[idx >>> 6] >>> idx) & 1L) == 0L) return null;
        return isDense() ? children[idx] : children[LeafNode.popcountBefore(childMask, idx)];
    }

    void putChild(int idx, LeafNode<V> leaf) {
        int word = idx >>> 6;
        long bit = 1L << idx;
        if ((childMask[word] & bit) != 0L) {
            if (isDense()) {
                children[idx] = leaf;
            } else {
                children[LeafNode.popcountBefore(childMask, idx)] = leaf;
            }
            return;
        }
        if (isDense()) {
            childMask[word] |= bit;
            children[idx] = leaf;
            childCount++;
            return;
        }
        if (childCount == PROMOTE_THRESHOLD) {
            promoteToDense();
            childMask[word] |= bit;
            children[idx] = leaf;
            childCount++;
            return;
        }
        int slot = LeafNode.popcountBefore(childMask, idx);
        if (childCount == children.length) {
            int nextCap = Math.min(PROMOTE_THRESHOLD, children.length << 1);
            @SuppressWarnings("unchecked")
            LeafNode<V>[] grown = (LeafNode<V>[]) new LeafNode<?>[nextCap];
            System.arraycopy(children, 0, grown, 0, slot);
            System.arraycopy(children, slot, grown, slot + 1, childCount - slot);
            children = grown;
        } else {
            System.arraycopy(children, slot, children, slot + 1, childCount - slot);
        }
        childMask[word] |= bit;
        children[slot] = leaf;
        childCount++;
    }

    void removeChild(int idx) {
        int word = idx >>> 6;
        long bit = 1L << idx;
        if ((childMask[word] & bit) == 0L) return;
        childMask[word] &= ~bit;
        if (isDense()) {
            children[idx] = null;
            childCount--;
            if (childCount <= DEMOTE_THRESHOLD && childCount > 0) {
                demoteToSparse();
            }
        } else {
            int slot = LeafNode.popcountBefore(childMask, idx);
            int tail = childCount - slot - 1;
            if (tail > 0) {
                System.arraycopy(children, slot + 1, children, slot, tail);
            }
            children[--childCount] = null;
            if (childCount > 0 && children.length > 8 && childCount <= (children.length >>> 2)) {
                children = Arrays.copyOf(children, children.length >>> 1);
            }
        }
    }

    /**
     * Removes all points inside {@code [minX..maxX] x [minY..maxY] x [minZ..maxZ]} that fall in this node's 64^3 cube.
     * Caller guarantees this node is owned by {@code epoch} (already cloned if shared) and the box intersects it.
     */
    int removeBox(int baseX, int baseY, int baseZ,
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
            long epoch, SpatialGrid.RevisionSource revisions) {
        int ixMin = (Math.max(minX, baseX) >>> LeafNode.SHIFT) & MASK;
        int ixMax = (Math.min(maxX, baseX | SPAN_MASK) >>> LeafNode.SHIFT) & MASK;
        int iyMin = (Math.max(minY, baseY) >>> LeafNode.SHIFT) & MASK;
        int iyMax = (Math.min(maxY, baseY | SPAN_MASK) >>> LeafNode.SHIFT) & MASK;
        int izMin = (Math.max(minZ, baseZ) >>> LeafNode.SHIFT) & MASK;
        int izMax = (Math.min(maxZ, baseZ | SPAN_MASK) >>> LeafNode.SHIFT) & MASK;
        long yzMask = LeafNode.yzBoxMask(iyMin, iyMax, izMin, izMax);

        int removedTotal = 0;
        for (int ix = ixMin; ix <= ixMax; ix++) {
            long hit = childMask[ix] & yzMask;
            if (hit == 0L) continue;
            int leafBaseX = baseX | (ix << LeafNode.SHIFT);
            int lxMin = Math.max(minX, leafBaseX) & LeafNode.MASK;
            int lxMax = Math.min(maxX, leafBaseX | LeafNode.MASK) & LeafNode.MASK;
            boolean fullX = lxMin == 0 && lxMax == LeafNode.MASK;
            while (hit != 0L) {
                int b = Long.numberOfTrailingZeros(hit);
                hit &= hit - 1L;
                int iy = b >>> 3;
                int iz = b & 7;
                int childIdx = (ix << 6) | b;
                LeafNode<V> leaf = getChild(childIdx);
                int leafBaseY = baseY | (iy << LeafNode.SHIFT);
                int leafBaseZ = baseZ | (iz << LeafNode.SHIFT);
                int lyMin = Math.max(minY, leafBaseY) & LeafNode.MASK;
                int lyMax = Math.min(maxY, leafBaseY | LeafNode.MASK) & LeafNode.MASK;
                int lzMin = Math.max(minZ, leafBaseZ) & LeafNode.MASK;
                int lzMax = Math.min(maxZ, leafBaseZ | LeafNode.MASK) & LeafNode.MASK;

                if (fullX && lyMin == 0 && lyMax == LeafNode.MASK && lzMin == 0 && lzMax == LeafNode.MASK) {
                    removedTotal += leaf.count;
                    removeChild(childIdx);
                } else {
                    if (leaf.createdEpoch != epoch) {
                        leaf = leaf.copy(epoch);
                        putChild(childIdx, leaf);
                    }
                    int removed = leaf.removeLocalBox(lxMin, lxMax, lyMin, lyMax, lzMin, lzMax, revisions.next());
                    if (removed > 0) {
                        removedTotal += removed;
                        if (leaf.count == 0) {
                            removeChild(childIdx);
                        }
                    }
                }
            }
        }
        totalPoints -= removedTotal;
        return removedTotal;
    }

    void forEachAll(int baseX, int baseY, int baseZ, SpatialGrid.Visitor<? super V> visitor) {
        if (isDense()) {
            for (int ix = 0; ix < DIM; ix++) {
                long word = childMask[ix];
                if (word == 0L) continue;
                int lxBase = baseX | (ix << LeafNode.SHIFT);
                int base = ix << 6;
                while (word != 0L) {
                    int b = Long.numberOfTrailingZeros(word);
                    word &= word - 1L;
                    children[base | b].forEachAll(
                            lxBase, baseY | ((b >>> 3) << LeafNode.SHIFT), baseZ | ((b & 7) << LeafNode.SHIFT),
                            visitor);
                }
            }
        } else {
            int slot = 0;
            for (int ix = 0; ix < DIM; ix++) {
                long word = childMask[ix];
                if (word == 0L) continue;
                int lxBase = baseX | (ix << LeafNode.SHIFT);
                while (word != 0L) {
                    int b = Long.numberOfTrailingZeros(word);
                    word &= word - 1L;
                    children[slot++].forEachAll(
                            lxBase, baseY | ((b >>> 3) << LeafNode.SHIFT), baseZ | ((b & 7) << LeafNode.SHIFT),
                            visitor);
                }
            }
        }
    }

    void forEachInBox(int baseX, int baseY, int baseZ,
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
            SpatialGrid.Visitor<? super V> visitor) {
        if (minX <= baseX && maxX >= (baseX | SPAN_MASK)
                && minY <= baseY && maxY >= (baseY | SPAN_MASK)
                && minZ <= baseZ && maxZ >= (baseZ | SPAN_MASK)) {
            forEachAll(baseX, baseY, baseZ, visitor);
            return;
        }
        int ixMin = (Math.max(minX, baseX) >>> LeafNode.SHIFT) & MASK;
        int ixMax = (Math.min(maxX, baseX | SPAN_MASK) >>> LeafNode.SHIFT) & MASK;
        int iyMin = (Math.max(minY, baseY) >>> LeafNode.SHIFT) & MASK;
        int iyMax = (Math.min(maxY, baseY | SPAN_MASK) >>> LeafNode.SHIFT) & MASK;
        int izMin = (Math.max(minZ, baseZ) >>> LeafNode.SHIFT) & MASK;
        int izMax = (Math.min(maxZ, baseZ | SPAN_MASK) >>> LeafNode.SHIFT) & MASK;
        long yzMask = LeafNode.yzBoxMask(iyMin, iyMax, izMin, izMax);

        if (isDense()) {
            for (int ix = ixMin; ix <= ixMax; ix++) {
                long hit = childMask[ix] & yzMask;
                if (hit == 0L) continue;
                int leafBaseX = baseX | (ix << LeafNode.SHIFT);
                int lxMin = Math.max(minX, leafBaseX) & LeafNode.MASK;
                int lxMax = Math.min(maxX, leafBaseX | LeafNode.MASK) & LeafNode.MASK;
                int base = ix << 6;
                while (hit != 0L) {
                    int b = Long.numberOfTrailingZeros(hit);
                    hit &= hit - 1L;
                    int leafBaseY = baseY | ((b >>> 3) << LeafNode.SHIFT);
                    int leafBaseZ = baseZ | ((b & 7) << LeafNode.SHIFT);
                    children[base | b].forEachLocalBox(
                            leafBaseX, leafBaseY, leafBaseZ,
                            lxMin, lxMax,
                            Math.max(minY, leafBaseY) & LeafNode.MASK,
                            Math.min(maxY, leafBaseY | LeafNode.MASK) & LeafNode.MASK,
                            Math.max(minZ, leafBaseZ) & LeafNode.MASK,
                            Math.min(maxZ, leafBaseZ | LeafNode.MASK) & LeafNode.MASK,
                            visitor);
                }
            }
        } else {
            int wordOffset = 0;
            for (int ix = 0; ix < ixMin; ix++) {
                wordOffset += Long.bitCount(childMask[ix]);
            }
            for (int ix = ixMin; ix <= ixMax; ix++) {
                long word = childMask[ix];
                if (word == 0L) continue;
                long hit = word & yzMask;
                if (hit != 0L) {
                    int leafBaseX = baseX | (ix << LeafNode.SHIFT);
                    int lxMin = Math.max(minX, leafBaseX) & LeafNode.MASK;
                    int lxMax = Math.min(maxX, leafBaseX | LeafNode.MASK) & LeafNode.MASK;
                    while (hit != 0L) {
                        int b = Long.numberOfTrailingZeros(hit);
                        hit &= hit - 1L;
                        int slot = wordOffset + Long.bitCount(word & ((1L << b) - 1L));
                        int leafBaseY = baseY | ((b >>> 3) << LeafNode.SHIFT);
                        int leafBaseZ = baseZ | ((b & 7) << LeafNode.SHIFT);
                        children[slot].forEachLocalBox(
                                leafBaseX, leafBaseY, leafBaseZ,
                                lxMin, lxMax,
                                Math.max(minY, leafBaseY) & LeafNode.MASK,
                                Math.min(maxY, leafBaseY | LeafNode.MASK) & LeafNode.MASK,
                                Math.max(minZ, leafBaseZ) & LeafNode.MASK,
                                Math.min(maxZ, leafBaseZ | LeafNode.MASK) & LeafNode.MASK,
                                visitor);
                    }
                }
                wordOffset += Long.bitCount(word);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void promoteToDense() {
        LeafNode<V>[] dense = (LeafNode<V>[]) new LeafNode<?>[SIZE];
        int slot = 0;
        for (int ix = 0; ix < DIM; ix++) {
            long word = childMask[ix];
            int base = ix << 6;
            while (word != 0L) {
                int b = Long.numberOfTrailingZeros(word);
                word &= word - 1L;
                dense[base | b] = children[slot++];
            }
        }
        children = dense;
    }

    @SuppressWarnings("unchecked")
    private void demoteToSparse() {
        int cap = 4;
        while (cap < childCount) cap <<= 1;
        LeafNode<V>[] sparse = (LeafNode<V>[]) new LeafNode<?>[Math.min(PROMOTE_THRESHOLD, cap)];
        int slot = 0;
        for (int ix = 0; ix < DIM; ix++) {
            long word = childMask[ix];
            int base = ix << 6;
            while (word != 0L) {
                int b = Long.numberOfTrailingZeros(word);
                word &= word - 1L;
                sparse[slot++] = children[base | b];
            }
        }
        children = sparse;
    }
}
