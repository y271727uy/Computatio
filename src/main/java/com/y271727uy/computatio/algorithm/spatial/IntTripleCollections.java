package com.y271727uy.computatio.algorithm.spatial;

/**
 * Primitive 3-int collections (cache-local interleaved set, FIFO queue with values, and leaf-revision stamp builder)
 * with zero coordinate boxing across the full 32-bit signed integer coordinate space.
 */
final class IntTripleCollections {
    private IntTripleCollections() {
    }

    static int hash(int x, int y, int z) {
        int h = (x * 0x9E3779B1) ^ (y * 0x85EBCA77) ^ (z * 0xC2B2AE3D);
        return h ^ (h >>> 16);
    }

    /**
     * Cache-local open-addressed 3-int set: each slot occupies 4 contiguous ints {@code [x, y, z, used]} (16 bytes),
     * keeping every probe inside a single CPU cache line.
     */
    static final class TripleSet {
        private int[] table;
        private int mask;
        private int size;
        private int resizeAt;

        TripleSet(int initialCapacity) {
            int cap = 16;
            while (cap < initialCapacity) cap <<= 1;
            table = new int[cap << 2];
            mask = cap - 1;
            resizeAt = (cap * 2) / 3;
        }

        boolean add(int x, int y, int z) {
            if (size >= resizeAt) rehash((mask + 1) << 1);
            int[] t = table;
            int m = mask;
            int slot = hash(x, y, z) & m;
            while (true) {
                int base = slot << 2;
                if (t[base + 3] == 0) {
                    t[base] = x;
                    t[base + 1] = y;
                    t[base + 2] = z;
                    t[base + 3] = 1;
                    size++;
                    return true;
                }
                if (t[base] == x && t[base + 1] == y && t[base + 2] == z) {
                    return false;
                }
                slot = (slot + 1) & m;
            }
        }

        private void rehash(int newCap) {
            int[] old = table;
            int[] next = new int[newCap << 2];
            int newMask = newCap - 1;
            for (int base = 0; base < old.length; base += 4) {
                if (old[base + 3] == 0) continue;
                int x = old[base], y = old[base + 1], z = old[base + 2];
                int slot = hash(x, y, z) & newMask;
                while (next[(slot << 2) + 3] != 0) slot = (slot + 1) & newMask;
                int nb = slot << 2;
                next[nb] = x;
                next[nb + 1] = y;
                next[nb + 2] = z;
                next[nb + 3] = 1;
            }
            table = next;
            mask = newMask;
            resizeAt = (newCap * 2) / 3;
        }
    }

    /** Growable circular FIFO queue storing {@code (x, y, z, value)} so BFS avoids re-fetching values on pop. */
    static final class TripleQueue<V> {
        private int[] coords; // 3 ints per entry: [x, y, z]
        private Object[] values;
        private int head;
        private int tail;
        private int size;

        TripleQueue(int initialCapacity) {
            int cap = 16;
            while (cap < initialCapacity) cap <<= 1;
            coords = new int[cap * 3];
            values = new Object[cap];
        }

        boolean isEmpty() {
            return size == 0;
        }

        void push(int x, int y, int z, V value) {
            if (size == values.length) grow();
            int base = tail * 3;
            coords[base] = x;
            coords[base + 1] = y;
            coords[base + 2] = z;
            values[tail] = value;
            tail = (tail + 1) & (values.length - 1);
            size++;
        }

        int headX() { return coords[head * 3]; }
        int headY() { return coords[head * 3 + 1]; }
        int headZ() { return coords[head * 3 + 2]; }

        @SuppressWarnings("unchecked")
        V headValue() { return (V) values[head]; }

        void pop() {
            values[head] = null;
            head = (head + 1) & (values.length - 1);
            size--;
        }

        private void grow() {
            int oldCap = values.length;
            int newCap = oldCap << 1;
            int[] nc = new int[newCap * 3];
            Object[] nv = new Object[newCap];
            int first = oldCap - head;
            System.arraycopy(coords, head * 3, nc, 0, first * 3);
            System.arraycopy(coords, 0, nc, first * 3, head * 3);
            System.arraycopy(values, head, nv, 0, first);
            System.arraycopy(values, 0, nv, first, head);
            coords = nc;
            values = nv;
            head = 0;
            tail = oldCap;
        }
    }

    /** Deduplicated builder for compact leaf-tile revision stamps with an 8-slot parity repeat filter. */
    static final class LeafStampBuilder {
        private int[] table = new int[16 << 2]; // [lx, ly, lz, used]
        private long[] revs = new long[16];
        private int mask = 15;
        private int size;
        private int resizeAt = 10;
        private int cacheMask;
        private final int[] cacheX = new int[8];
        private final int[] cacheY = new int[8];
        private final int[] cacheZ = new int[8];

        void record(int lx, int ly, int lz, long revision) {
            int cSlot = ((lx & 1) << 2) | ((ly & 1) << 1) | (lz & 1);
            int cBit = 1 << cSlot;
            if ((cacheMask & cBit) != 0 && cacheX[cSlot] == lx && cacheY[cSlot] == ly && cacheZ[cSlot] == lz) {
                return;
            }
            cacheMask |= cBit;
            cacheX[cSlot] = lx;
            cacheY[cSlot] = ly;
            cacheZ[cSlot] = lz;

            if (size >= resizeAt) rehash((mask + 1) << 1);
            int[] t = table;
            int m = mask;
            int slot = hash(lx, ly, lz) & m;
            while (true) {
                int base = slot << 2;
                if (t[base + 3] == 0) {
                    t[base] = lx;
                    t[base + 1] = ly;
                    t[base + 2] = lz;
                    t[base + 3] = 1;
                    revs[slot] = revision;
                    size++;
                    return;
                }
                if (t[base] == lx && t[base + 1] == ly && t[base + 2] == lz) return;
                slot = (slot + 1) & m;
            }
        }

        LeafStamp build() {
            if (size == 0) return LeafStamp.EMPTY;
            int[] outX = new int[size];
            int[] outY = new int[size];
            int[] outZ = new int[size];
            long[] outRev = new long[size];
            int[] t = table;
            int n = 0;
            int cap = mask + 1;
            for (int slot = 0; slot < cap; slot++) {
                int base = slot << 2;
                if (t[base + 3] == 0) continue;
                outX[n] = t[base];
                outY[n] = t[base + 1];
                outZ[n] = t[base + 2];
                outRev[n] = revs[slot];
                n++;
            }
            return new LeafStamp(outX, outY, outZ, outRev);
        }

        private void rehash(int newCap) {
            int[] old = table;
            long[] oldRevs = revs;
            int[] next = new int[newCap << 2];
            long[] nextRevs = new long[newCap];
            int newMask = newCap - 1;
            int oldCap = mask + 1;
            for (int slot = 0; slot < oldCap; slot++) {
                int base = slot << 2;
                if (old[base + 3] == 0) continue;
                int x = old[base], y = old[base + 1], z = old[base + 2];
                int ns = hash(x, y, z) & newMask;
                while (next[(ns << 2) + 3] != 0) ns = (ns + 1) & newMask;
                int nb = ns << 2;
                next[nb] = x;
                next[nb + 1] = y;
                next[nb + 2] = z;
                next[nb + 3] = 1;
                nextRevs[ns] = oldRevs[slot];
            }
            table = next;
            revs = nextRevs;
            mask = newMask;
            resizeAt = (newCap * 2) / 3;
        }
    }
}
