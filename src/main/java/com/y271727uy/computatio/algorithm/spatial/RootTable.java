package com.y271727uy.computatio.algorithm.spatial;

/**
 * Open-addressed primitive 3-int hash table mapping {@code (rx, ry, rz)} 64^3 tile coordinates to
 * {@link InternalNode}s. Uses backward-shift deletion (no tombstones) and zero key boxing across the full 32-bit
 * coordinate space.
 */
final class RootTable<V> {
    private static final int INITIAL_CAPACITY = 16;

    final long createdEpoch;
    int[] keysX;
    int[] keysY;
    int[] keysZ;
    InternalNode<V>[] nodes;
    int mask;
    int size;
    int resizeThreshold;

    @SuppressWarnings("unchecked")
    RootTable(long createdEpoch) {
        this.createdEpoch = createdEpoch;
        this.keysX = new int[INITIAL_CAPACITY];
        this.keysY = new int[INITIAL_CAPACITY];
        this.keysZ = new int[INITIAL_CAPACITY];
        this.nodes = (InternalNode<V>[]) new InternalNode<?>[INITIAL_CAPACITY];
        this.mask = INITIAL_CAPACITY - 1;
        this.size = 0;
        this.resizeThreshold = (INITIAL_CAPACITY * 2) / 3;
    }

    private RootTable(long createdEpoch, int[] keysX, int[] keysY, int[] keysZ, InternalNode<V>[] nodes,
            int mask, int size, int resizeThreshold) {
        this.createdEpoch = createdEpoch;
        this.keysX = keysX;
        this.keysY = keysY;
        this.keysZ = keysZ;
        this.nodes = nodes;
        this.mask = mask;
        this.size = size;
        this.resizeThreshold = resizeThreshold;
    }

    RootTable<V> copy(long newEpoch) {
        return new RootTable<>(newEpoch, keysX.clone(), keysY.clone(), keysZ.clone(), nodes.clone(),
                mask, size, resizeThreshold);
    }

    static int hash(int rx, int ry, int rz) {
        int h = rx * 0x9E3779B1;
        h = (h ^ Integer.rotateLeft(ry * 0x85EBCA77, 11)) * 0xC2B2AE3D;
        h = (h ^ Integer.rotateLeft(rz * 0x27D4EB2F, 21)) * 0x165667B1;
        return h ^ (h >>> 16);
    }

    InternalNode<V> get(int rx, int ry, int rz) {
        int slot = hash(rx, ry, rz) & mask;
        while (true) {
            InternalNode<V> node = nodes[slot];
            if (node == null) return null;
            if (keysX[slot] == rx && keysY[slot] == ry && keysZ[slot] == rz) return node;
            slot = (slot + 1) & mask;
        }
    }

    void put(int rx, int ry, int rz, InternalNode<V> node) {
        if (size >= resizeThreshold) {
            rehash(nodes.length << 1);
        }
        int slot = hash(rx, ry, rz) & mask;
        while (true) {
            InternalNode<V> existing = nodes[slot];
            if (existing == null) {
                keysX[slot] = rx;
                keysY[slot] = ry;
                keysZ[slot] = rz;
                nodes[slot] = node;
                size++;
                return;
            }
            if (keysX[slot] == rx && keysY[slot] == ry && keysZ[slot] == rz) {
                nodes[slot] = node;
                return;
            }
            slot = (slot + 1) & mask;
        }
    }

    InternalNode<V> remove(int rx, int ry, int rz) {
        int slot = hash(rx, ry, rz) & mask;
        while (true) {
            InternalNode<V> existing = nodes[slot];
            if (existing == null) return null;
            if (keysX[slot] == rx && keysY[slot] == ry && keysZ[slot] == rz) {
                deleteAt(slot);
                return existing;
            }
            slot = (slot + 1) & mask;
        }
    }

    void deleteAt(int slot) {
        size--;
        int hole = slot;
        int cur = (slot + 1) & mask;
        while (true) {
            InternalNode<V> candidate = nodes[cur];
            if (candidate == null) {
                nodes[hole] = null;
                break;
            }
            int ideal = hash(keysX[cur], keysY[cur], keysZ[cur]) & mask;
            if (((cur - ideal) & mask) >= ((cur - hole) & mask)) {
                keysX[hole] = keysX[cur];
                keysY[hole] = keysY[cur];
                keysZ[hole] = keysZ[cur];
                nodes[hole] = candidate;
                hole = cur;
            }
            cur = (cur + 1) & mask;
        }
        if (nodes.length > INITIAL_CAPACITY && size <= (nodes.length >>> 3)) {
            rehash(nodes.length >>> 1);
        }
    }

    @SuppressWarnings("unchecked")
    private void rehash(int newCap) {
        int[] oldX = keysX;
        int[] oldY = keysY;
        int[] oldZ = keysZ;
        InternalNode<V>[] oldNodes = nodes;

        keysX = new int[newCap];
        keysY = new int[newCap];
        keysZ = new int[newCap];
        nodes = (InternalNode<V>[]) new InternalNode<?>[newCap];
        mask = newCap - 1;
        resizeThreshold = (newCap * 2) / 3;

        for (int i = 0; i < oldNodes.length; i++) {
            InternalNode<V> node = oldNodes[i];
            if (node == null) continue;
            int rx = oldX[i];
            int ry = oldY[i];
            int rz = oldZ[i];
            int slot = hash(rx, ry, rz) & mask;
            while (nodes[slot] != null) slot = (slot + 1) & mask;
            keysX[slot] = rx;
            keysY[slot] = ry;
            keysZ[slot] = rz;
            nodes[slot] = node;
        }
    }
}
