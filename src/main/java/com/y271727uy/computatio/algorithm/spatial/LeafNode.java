package com.y271727uy.computatio.algorithm.spatial;

import java.util.Arrays;

/**
 * 8x8x8 sparse/dense adaptive bitmask leaf (512 cells).
 *
 * <p>Indexing order is {@code idx = (lx << 6) | (ly << 3) | lz}, so {@code mask[lx]} holds all 64 cells of the
 * {@code lx}-slice, with each {@code ly} occupying one byte and {@code lz} occupying the 8 bits of that byte. Sub-box
 * filtering reduces to one 64-bit {@code yzMask} AND per {@code lx}-slice.</p>
 *
 * <p>Up to {@value #PROMOTE_THRESHOLD} entries, values live in a compact popcount-indexed array (no index array
 * required). Beyond that, storage switches to a direct 512-slot array, demoting at {@value #DEMOTE_THRESHOLD}.</p>
 */
final class LeafNode<V> {
    static final int SHIFT = 3;
    static final int DIM = 1 << SHIFT;          // 8
    static final int MASK = DIM - 1;            // 7
    static final int SIZE = DIM * DIM * DIM;    // 512
    private static final int PROMOTE_THRESHOLD = 64;
    private static final int DEMOTE_THRESHOLD = 32;
    private static final long BYTE_BROADCAST = 0x0101_0101_0101_0101L;

    final long createdEpoch;
    final long[] mask;
    Object[] values;
    int count;
    long revision;

    LeafNode(long createdEpoch, long revision) {
        this.createdEpoch = createdEpoch;
        this.mask = new long[DIM];
        this.values = new Object[4];
        this.count = 0;
        this.revision = revision;
    }

    private LeafNode(long createdEpoch, long[] mask, Object[] values, int count, long revision) {
        this.createdEpoch = createdEpoch;
        this.mask = mask;
        this.values = values;
        this.count = count;
        this.revision = revision;
    }

    LeafNode<V> copy(long newEpoch) {
        return new LeafNode<>(newEpoch, mask.clone(), values.clone(), count, revision);
    }

    static int localIndex(int x, int y, int z) {
        return ((x & MASK) << 6) | ((y & MASK) << 3) | (z & MASK);
    }

    static long yzBoxMask(int lyMin, int lyMax, int lzMin, int lzMax) {
        long zBits = ((1L << (lzMax - lzMin + 1)) - 1L) << lzMin;
        long repeated = zBits * BYTE_BROADCAST;
        long loMask = ~0L << (lyMin << 3);
        long hiMask = lyMax == 7 ? ~0L : ((1L << ((lyMax + 1) << 3)) - 1L);
        return repeated & loMask & hiMask;
    }

    static int popcountBefore(long[] mask, int idx) {
        int word = idx >>> 6;
        int c = Long.bitCount(mask[word] & ((1L << idx) - 1L));
        for (int w = 0; w < word; w++) {
            c += Long.bitCount(mask[w]);
        }
        return c;
    }

    boolean isDense() {
        return values.length == SIZE;
    }

    boolean contains(int idx) {
        return ((mask[idx >>> 6] >>> idx) & 1L) != 0L;
    }

    @SuppressWarnings("unchecked")
    V get(int idx) {
        if (((mask[idx >>> 6] >>> idx) & 1L) == 0L) return null;
        return isDense() ? (V) values[idx] : (V) values[popcountBefore(mask, idx)];
    }

    @SuppressWarnings("unchecked")
    V put(int idx, V value, long nextRevision) {
        int word = idx >>> 6;
        long bit = 1L << idx;
        if ((mask[word] & bit) != 0L) {
            V prev;
            if (isDense()) {
                prev = (V) values[idx];
                values[idx] = value;
            } else {
                int slot = popcountBefore(mask, idx);
                prev = (V) values[slot];
                values[slot] = value;
            }
            revision = nextRevision;
            return prev;
        }
        if (isDense()) {
            mask[word] |= bit;
            values[idx] = value;
            count++;
            revision = nextRevision;
            return null;
        }
        if (count == PROMOTE_THRESHOLD) {
            promoteToDense();
            mask[word] |= bit;
            values[idx] = value;
            count++;
            revision = nextRevision;
            return null;
        }
        int slot = popcountBefore(mask, idx);
        if (count == values.length) {
            int nextCap = Math.min(PROMOTE_THRESHOLD, values.length << 1);
            Object[] grown = new Object[nextCap];
            System.arraycopy(values, 0, grown, 0, slot);
            System.arraycopy(values, slot, grown, slot + 1, count - slot);
            values = grown;
        } else {
            System.arraycopy(values, slot, values, slot + 1, count - slot);
        }
        mask[word] |= bit;
        values[slot] = value;
        count++;
        revision = nextRevision;
        return null;
    }

    @SuppressWarnings("unchecked")
    V remove(int idx, long nextRevision) {
        int word = idx >>> 6;
        long bit = 1L << idx;
        if ((mask[word] & bit) == 0L) return null;
        mask[word] &= ~bit;
        V prev;
        if (isDense()) {
            prev = (V) values[idx];
            values[idx] = null;
            count--;
            if (count <= DEMOTE_THRESHOLD && count > 0) {
                demoteToSparse();
            }
        } else {
            int slot = popcountBefore(mask, idx);
            prev = (V) values[slot];
            int tail = count - slot - 1;
            if (tail > 0) {
                System.arraycopy(values, slot + 1, values, slot, tail);
            }
            values[--count] = null;
            if (count > 0 && values.length > 8 && count <= (values.length >>> 2)) {
                values = Arrays.copyOf(values, values.length >>> 1);
            }
        }
        revision = nextRevision;
        return prev;
    }

    /** Removes all entries within local inclusive bounds {@code [lxMin..lxMax] x [lyMin..lyMax] x [lzMin..lzMax]}. */
    int removeLocalBox(int lxMin, int lxMax, int lyMin, int lyMax, int lzMin, int lzMax, long nextRevision) {
        long yzMask = yzBoxMask(lyMin, lyMax, lzMin, lzMax);
        int removed = 0;
        if (isDense()) {
            for (int lx = lxMin; lx <= lxMax; lx++) {
                long hit = mask[lx] & yzMask;
                if (hit == 0L) continue;
                mask[lx] &= ~hit;
                int base = lx << 6;
                while (hit != 0L) {
                    int b = Long.numberOfTrailingZeros(hit);
                    hit &= hit - 1L;
                    values[base | b] = null;
                    removed++;
                }
            }
            if (removed > 0) {
                count -= removed;
                if (count <= DEMOTE_THRESHOLD && count > 0) {
                    demoteToSparse();
                }
                revision = nextRevision;
            }
            return removed;
        }
        // Sparse path: first verify whether any bit intersects before rewriting.
        for (int lx = lxMin; lx <= lxMax; lx++) {
            removed += Long.bitCount(mask[lx] & yzMask);
        }
        if (removed == 0) return 0;
        int remaining = count - removed;
        if (remaining == 0) {
            Arrays.fill(mask, 0L);
            Arrays.fill(values, 0, count, null);
            count = 0;
            revision = nextRevision;
            return removed;
        }
        int newCap = values.length;
        while (newCap > 8 && remaining <= (newCap >>> 2)) newCap >>>= 1;
        Object[] nextValues = newCap == values.length ? values : new Object[newCap];
        int read = 0;
        int write = 0;
        for (int lx = 0; lx < DIM; lx++) {
            long word = mask[lx];
            if (word == 0L) continue;
            long clear = (lx >= lxMin && lx <= lxMax) ? (word & yzMask) : 0L;
            if (clear == 0L) {
                int bits = Long.bitCount(word);
                if (write != read || nextValues != values) {
                    System.arraycopy(values, read, nextValues, write, bits);
                }
                read += bits;
                write += bits;
            } else {
                long cur = word;
                while (cur != 0L) {
                    long lowest = cur & -cur;
                    if ((clear & lowest) == 0L) {
                        nextValues[write++] = values[read];
                    }
                    read++;
                    cur ^= lowest;
                }
                mask[lx] = word & ~clear;
            }
        }
        if (nextValues == values) {
            Arrays.fill(values, write, count, null);
        }
        values = nextValues;
        count = remaining;
        revision = nextRevision;
        return removed;
    }

    @SuppressWarnings("unchecked")
    void forEachAll(int baseX, int baseY, int baseZ, SpatialGrid.Visitor<? super V> visitor) {
        if (isDense()) {
            for (int lx = 0; lx < DIM; lx++) {
                long word = mask[lx];
                if (word == 0L) continue;
                int x = baseX | lx;
                int base = lx << 6;
                while (word != 0L) {
                    int b = Long.numberOfTrailingZeros(word);
                    word &= word - 1L;
                    visitor.accept(x, baseY | (b >>> 3), baseZ | (b & 7), (V) values[base | b]);
                }
            }
        } else {
            int slot = 0;
            for (int lx = 0; lx < DIM; lx++) {
                long word = mask[lx];
                if (word == 0L) continue;
                int x = baseX | lx;
                while (word != 0L) {
                    int b = Long.numberOfTrailingZeros(word);
                    word &= word - 1L;
                    visitor.accept(x, baseY | (b >>> 3), baseZ | (b & 7), (V) values[slot++]);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    void forEachLocalBox(int baseX, int baseY, int baseZ,
            int lxMin, int lxMax, int lyMin, int lyMax, int lzMin, int lzMax,
            SpatialGrid.Visitor<? super V> visitor) {
        if (lxMin == 0 && lxMax == 7 && lyMin == 0 && lyMax == 7 && lzMin == 0 && lzMax == 7) {
            forEachAll(baseX, baseY, baseZ, visitor);
            return;
        }
        long yzMask = yzBoxMask(lyMin, lyMax, lzMin, lzMax);
        if (isDense()) {
            for (int lx = lxMin; lx <= lxMax; lx++) {
                long hit = mask[lx] & yzMask;
                if (hit == 0L) continue;
                int x = baseX | lx;
                int base = lx << 6;
                while (hit != 0L) {
                    int b = Long.numberOfTrailingZeros(hit);
                    hit &= hit - 1L;
                    visitor.accept(x, baseY | (b >>> 3), baseZ | (b & 7), (V) values[base | b]);
                }
            }
        } else {
            int wordOffset = 0;
            for (int lx = 0; lx < lxMin; lx++) {
                wordOffset += Long.bitCount(mask[lx]);
            }
            for (int lx = lxMin; lx <= lxMax; lx++) {
                long word = mask[lx];
                if (word == 0L) continue;
                long hit = word & yzMask;
                if (hit != 0L) {
                    int x = baseX | lx;
                    while (hit != 0L) {
                        int b = Long.numberOfTrailingZeros(hit);
                        hit &= hit - 1L;
                        int slot = wordOffset + Long.bitCount(word & ((1L << b) - 1L));
                        visitor.accept(x, baseY | (b >>> 3), baseZ | (b & 7), (V) values[slot]);
                    }
                }
                wordOffset += Long.bitCount(word);
            }
        }
    }

    private void promoteToDense() {
        Object[] dense = new Object[SIZE];
        int slot = 0;
        for (int lx = 0; lx < DIM; lx++) {
            long word = mask[lx];
            int base = lx << 6;
            while (word != 0L) {
                int b = Long.numberOfTrailingZeros(word);
                word &= word - 1L;
                dense[base | b] = values[slot++];
            }
        }
        values = dense;
    }

    private void demoteToSparse() {
        int cap = 4;
        while (cap < count) cap <<= 1;
        Object[] sparse = new Object[Math.min(PROMOTE_THRESHOLD, cap)];
        int slot = 0;
        for (int lx = 0; lx < DIM; lx++) {
            long word = mask[lx];
            int base = lx << 6;
            while (word != 0L) {
                int b = Long.numberOfTrailingZeros(word);
                word &= word - 1L;
                sparse[slot++] = values[base | b];
            }
        }
        values = sparse;
    }
}
