package com.y271727uy.computatio.api.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SpatialSearch3iTest {

    enum Role { CONNECTOR, EXTENDED_UP_NODE }

    private static final SpatialSearch3i.NeighborRule<Role> ASYMMETRIC_UP2_RULE = (x, y, z, role, sink) -> {
        SpatialSearch3i.emitCardinal6(x, y, z, sink);
        if (role == Role.EXTENDED_UP_NODE && y <= Integer.MAX_VALUE - 2) {
            sink.accept(x, y + 2, z);
        }
    };

    @Test
    void directedAsymmetricRuleRespectsDirectionality() {
        var index = new SpatialIndex3i<Role>();
        // Floor connectors at y=0, active node at (1, 1, 0), elevated node at (1, 3, 0) with air at (1, 2, 0).
        // Another elevated node at (0, 2, 0) above a pure connector at (0, 0, 0) should NOT be reached.
        index.put(0, 0, 0, Role.CONNECTOR);
        index.put(1, 0, 0, Role.CONNECTOR);
        index.put(1, 1, 0, Role.EXTENDED_UP_NODE);
        index.put(1, 3, 0, Role.EXTENDED_UP_NODE);
        index.put(0, 2, 0, Role.EXTENDED_UP_NODE); // air at (0, 1, 0), connector at (0, 0, 0) cannot jump +2

        var fromFloor = SpatialSearch3i.traverse(index, 0, 0, 0, ASYMMETRIC_UP2_RULE, 100);
        assertFalse(fromFloor.truncated());
        Set<Point3i> reached = new HashSet<>(fromFloor.entries().stream().map(SpatialEntry3i::point).toList());
        assertEquals(Set.of(
                new Point3i(0, 0, 0),
                new Point3i(1, 0, 0),
                new Point3i(1, 1, 0),
                new Point3i(1, 3, 0)), reached);
        assertFalse(reached.contains(new Point3i(0, 2, 0)));

        // Starting from the elevated node (1, 3, 0) cannot jump DOWN -2 to (1, 1, 0).
        var fromElevated = SpatialSearch3i.traverse(index, 1, 3, 0, ASYMMETRIC_UP2_RULE, 100);
        assertEquals(List.of(new Point3i(1, 3, 0)),
                fromElevated.entries().stream().map(SpatialEntry3i::point).toList());
    }

    @Test
    void regionStampInvalidatesOnBoundaryEmptyLeafAdditionsAndModifications() {
        var index = new SpatialIndex3i<Role>();
        // Place node at x = 7 (edge of leaf tile 0); adjacent x = 8 is inside EMPTY leaf tile 1!
        index.put(7, 0, 0, Role.EXTENDED_UP_NODE);

        var res = SpatialSearch3i.traverse(index, 7, 0, 0, ASYMMETRIC_UP2_RULE, 100);
        RegionStamp stamp = res.stamp();
        assertTrue(index.isValid(stamp));

        // 1) Distant mutation in unrelated leaf does NOT invalidate the stamp.
        index.put(100, 100, 100, Role.CONNECTOR);
        assertTrue(index.isValid(stamp));

        // 2) Placing a node in previously EMPTY adjacent leaf (8, 0, 0) MUST invalidate the stamp!
        index.put(8, 0, 0, Role.CONNECTOR);
        assertFalse(index.isValid(stamp));

        // 3) Re-traverse and verify value overwrite invalidates stamp.
        RegionStamp stamp2 = SpatialSearch3i.traverse(index, 7, 0, 0, ASYMMETRIC_UP2_RULE, 100).stamp();
        assertTrue(index.isValid(stamp2));
        index.put(8, 0, 0, Role.EXTENDED_UP_NODE);
        assertFalse(index.isValid(stamp2));

        // 4) Re-traverse, remove and re-add exact same coordinate -> recreated leaf has fresh revision -> invalid!
        RegionStamp stamp3 = SpatialSearch3i.traverse(index, 7, 0, 0, ASYMMETRIC_UP2_RULE, 100).stamp();
        assertTrue(index.isValid(stamp3));
        index.remove(8, 0, 0);
        assertFalse(index.isValid(stamp3));
        index.put(8, 0, 0, Role.EXTENDED_UP_NODE);
        assertFalse(index.isValid(stamp3));
    }

    @Test
    void absentStartAndSeedTraversalAndTruncation() {
        var index = new SpatialIndex3i<String>();
        var empty = SpatialSearch3i.traverse(index, 3, 4, 5, SpatialSearch3i.CARDINAL_6, 10);
        assertTrue(empty.isEmpty());
        assertFalse(empty.truncated());
        assertTrue(index.isValid(empty.stamp()));

        // Placing at previously empty start invalidates the stamp.
        index.put(3, 4, 5, "a");
        assertFalse(index.isValid(empty.stamp()));

        index.put(4, 4, 5, "b");
        index.put(5, 4, 5, "c");

        // Truncation checks.
        var cap0 = SpatialSearch3i.traverse(index, 3, 4, 5, SpatialSearch3i.CARDINAL_6, 0);
        assertTrue(cap0.isEmpty());
        assertTrue(cap0.truncated());

        var cap2 = SpatialSearch3i.traverse(index, 3, 4, 5, SpatialSearch3i.CARDINAL_6, 2);
        assertEquals(2, cap2.size());
        assertTrue(cap2.truncated());

        var cap3 = SpatialSearch3i.traverse(index, 3, 4, 5, SpatialSearch3i.CARDINAL_6, 3);
        assertEquals(3, cap3.size());
        assertFalse(cap3.truncated());

        // Seed traversal from an external unindexed coordinate (2, 4, 5) reaches (3, 4, 5) -> (4, 4, 5) -> (5, 4, 5).
        var fromSeed = SpatialSearch3i.traverseFromSeed(index, 2, 4, 5, "seed", SpatialSearch3i.CARDINAL_6, 10);
        assertEquals(List.of("a", "b", "c"), fromSeed.entries().stream().map(SpatialEntry3i::value).toList());
        assertFalse(fromSeed.truncated());
    }

    @Test
    void deepChainNoStackOverflowAnd32BitBoundariesNoWrap() {
        var index = new SpatialIndex3i<Integer>();
        int length = 20_000;
        for (int i = 0; i < length; i++) {
            index.put(i, 0, 0, i);
        }
        var chain = SpatialSearch3i.traverse(index, 0, 0, 0, SpatialSearch3i.CARDINAL_6, length + 10);
        assertEquals(length, chain.size());
        assertFalse(chain.truncated());

        // 32-bit boundary: MAX_VALUE and MIN_VALUE must NOT wrap around into each other!
        var boundary = new SpatialIndex3i<String>();
        boundary.put(Integer.MAX_VALUE, 0, 0, "max");
        boundary.put(Integer.MIN_VALUE, 0, 0, "min");
        var res = SpatialSearch3i.traverse(boundary, Integer.MAX_VALUE, 0, 0, SpatialSearch3i.MOORE_26, 10);
        assertEquals(List.of("max"), res.entries().stream().map(SpatialEntry3i::value).toList());
    }

    @Test
    void randomizedConnectivityOracle() {
        Random rng = new Random(998244353L);
        var index = new SpatialIndex3i<Role>();
        var map = new HashMap<Point3i, Role>();

        for (int i = 0; i < 600; i++) {
            int x = rng.nextInt(16) - 8;
            int y = rng.nextInt(16) - 8;
            int z = rng.nextInt(16) - 8;
            Role role = rng.nextBoolean() ? Role.CONNECTOR : Role.EXTENDED_UP_NODE;
            index.put(x, y, z, role);
            map.put(new Point3i(x, y, z), role);
        }

        for (int trial = 0; trial < 50; trial++) {
            int sx = rng.nextInt(16) - 8;
            int sy = rng.nextInt(16) - 8;
            int sz = rng.nextInt(16) - 8;

            var actual = SpatialSearch3i.traverse(index, sx, sy, sz, ASYMMETRIC_UP2_RULE, 10_000);
            Set<Point3i> actualSet = new HashSet<>(actual.entries().stream().map(SpatialEntry3i::point).toList());
            Set<Point3i> expectedSet = oracleReach(map, new Point3i(sx, sy, sz));
            assertEquals(expectedSet, actualSet);
            assertTrue(index.isValid(actual.stamp()));
        }
    }

    private static Set<Point3i> oracleReach(HashMap<Point3i, Role> map, Point3i start) {
        if (!map.containsKey(start)) return Set.of();
        Set<Point3i> visited = new HashSet<>();
        ArrayDeque<Point3i> queue = new ArrayDeque<>();
        visited.add(start);
        queue.add(start);
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (!queue.isEmpty()) {
            Point3i p = queue.removeFirst();
            Role r = map.get(p);
            for (int[] d : dirs) {
                Point3i n = p.offset(d[0], d[1], d[2]);
                if (map.containsKey(n) && visited.add(n)) queue.addLast(n);
            }
            if (r == Role.EXTENDED_UP_NODE) {
                Point3i up2 = p.offset(0, 2, 0);
                if (map.containsKey(up2) && visited.add(up2)) queue.addLast(up2);
            }
        }
        return visited;
    }
}
