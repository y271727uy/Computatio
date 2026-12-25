package com.y271727uy.computatio.algorithm.spatial;

import java.util.Arrays;

/**
 * Immutable flat array of leaf-tile coordinates and their revisions at observation time.
 */
public final class LeafStamp {
    public static final LeafStamp EMPTY = new LeafStamp(new int[0], new int[0], new int[0], new long[0]);

    final int[] leafX;
    final int[] leafY;
    final int[] leafZ;
    final long[] revisions;

    LeafStamp(int[] leafX, int[] leafY, int[] leafZ, long[] revisions) {
        this.leafX = leafX;
        this.leafY = leafY;
        this.leafZ = leafZ;
        this.revisions = revisions;
    }

    public int leafCount() {
        return leafX.length;
    }

    public boolean isEmpty() {
        return leafX.length == 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof LeafStamp other)) return false;
        return Arrays.equals(leafX, other.leafX)
                && Arrays.equals(leafY, other.leafY)
                && Arrays.equals(leafZ, other.leafZ)
                && Arrays.equals(revisions, other.revisions);
    }

    @Override
    public int hashCode() {
        int h = Arrays.hashCode(leafX);
        h = 31 * h + Arrays.hashCode(leafY);
        h = 31 * h + Arrays.hashCode(leafZ);
        return 31 * h + Arrays.hashCode(revisions);
    }
}
