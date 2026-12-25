package com.y271727uy.computatio.api.spatial;

import static org.junit.jupiter.api.Assertions.*;

import com.y271727uy.computatio.api.diff.ChangeSet;
import com.y271727uy.computatio.api.diff.Diff;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class SpatialIndex3iTest {

    @Test
    void basicCrudAndVersion() {
        var index = new SpatialIndex3i<String>();
        assertTrue(index.isEmpty());
        assertEquals(0, index.size());
        assertEquals(0L, index.version());

        assertNull(index.put(1, -2, 3, "a"));
        assertEquals(1, index.size());
        assertEquals(1L, index.version());
        assertEquals("a", index.get(1, -2, 3));
        assertTrue(index.contains(1, -2, 3));
        assertFalse(index.contains(1, -2, 4));

        assertEquals("a", index.put(1, -2, 3, "b"));
        assertEquals(1, index.size());
        assertEquals(2L, index.version());
        assertEquals("b", index.get(new Point3i(1, -2, 3)));

        // Removing absent point does not bump version.
        assertNull(index.remove(99, 99, 99));
        assertEquals(2L, index.version());

        assertEquals("b", index.remove(1, -2, 3));
        assertTrue(index.isEmpty());
        assertEquals(3L, index.version());
        assertNull(index.get(1, -2, 3));

        // Clearing empty index does not bump version.
        index.clear();
        assertEquals(3L, index.version());
    }

    @Test
    void leafAndInternalSparseDensePromotionDemotion() {
        var index = new SpatialIndex3i<Integer>();
        var expected = new HashMap<Point3i, Integer>();

        // 1) Promote a single 8x8x8 leaf from sparse -> dense (count > 64) and demote back -> empty.
        int id = 0;
        for (int x = -8; x < 0; x++) {
            for (int y = 0; y < 8; y++) {
                for (int z = 8; z < 16; z++) {
                    if ((x + y + z) % 2 == 0) { // 256 entries in one leaf
                        index.put(x, y, z, id);
                        expected.put(new Point3i(x, y, z), id);
                        id++;
                    }
                }
            }
        }
        assertEquals(expected.size(), index.size());
        assertMatchesMap(index, expected);

        // Remove down to 20 entries (below demotion threshold 32) and verify.
        var toRemove = new ArrayList<>(expected.keySet()).subList(0, expected.size() - 20);
        for (Point3i p : toRemove) {
            assertEquals(expected.remove(p), index.remove(p));
        }
        assertMatchesMap(index, expected);

        // 2) Promote a single 64x64x64 internal node from sparse -> dense (> 64 child leaves) and demote back.
        for (int lx = 0; lx < 8; lx++) {
            for (int ly = 0; ly < 4; ly++) {
                for (int lz = 0; lz < 4; lz++) { // 128 distinct leaves in internal tile (0, 0, 0)
                    int x = lx * 8 + 3;
                    int y = ly * 8 + 5;
                    int z = lz * 8 + 1;
                    index.put(x, y, z, id);
                    expected.put(new Point3i(x, y, z), id);
                    id++;
                }
            }
        }
        assertMatchesMap(index, expected);

        // RemoveBox covering half of the internal node.
        int removed = index.removeBox(0, 0, 0, 31, 63, 63);
        int expectedRemoved = 0;
        var it = expected.entrySet().iterator();
        while (it.hasNext()) {
            Point3i p = it.next().getKey();
            if (p.x() >= 0 && p.x() <= 31 && p.y() >= 0 && p.y() <= 63 && p.z() >= 0 && p.z() <= 63) {
                it.remove();
                expectedRemoved++;
            }
        }
        assertEquals(expectedRemoved, removed);
        assertMatchesMap(index, expected);

        // Remove everything remaining.
        for (Point3i p : List.copyOf(expected.keySet())) {
            assertEquals(expected.remove(p), index.remove(p));
        }
        assertTrue(index.isEmpty());
    }

    @Test
    void extreme32BitCoordinatesNoOverflow() {
        var index = new SpatialIndex3i<String>();
        Point3i minCorner = new Point3i(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE);
        Point3i maxCorner = new Point3i(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        Point3i nearMin = new Point3i(Integer.MIN_VALUE + 1, Integer.MIN_VALUE, Integer.MIN_VALUE);
        Point3i origin = new Point3i(0, 0, 0);

        index.put(minCorner, "min");
        index.put(maxCorner, "max");
        index.put(nearMin, "nearMin");
        index.put(origin, "origin");

        assertEquals("min", index.get(minCorner));
        assertEquals("max", index.get(maxCorner));
        assertEquals("nearMin", index.get(nearMin));
        assertEquals("origin", index.get(origin));

        // Exact K-NN across full 32-bit span (distances exceed Long.MAX_VALUE!).
        var knnFromMin = index.kNearest(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, 4);
        assertEquals(List.of("min", "nearMin", "origin", "max"),
                knnFromMin.stream().map(SpatialEntry3i::value).toList());

        var knnFromMax = index.kNearest(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, 4);
        assertEquals(List.of("max", "origin", "nearMin", "min"),
                knnFromMax.stream().map(SpatialEntry3i::value).toList());

        // Exact tie-breaking near Integer.MIN_VALUE where double precision would lose low bits if done naively.
        var tieIndex = new SpatialIndex3i<String>();
        tieIndex.put(Integer.MIN_VALUE + 1, Integer.MAX_VALUE, Integer.MAX_VALUE, "closer-by-1");
        tieIndex.put(Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, "farther-by-1");
        var nearestToMax = tieIndex.kNearest(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, 2);
        assertEquals(List.of("closer-by-1", "farther-by-1"),
                nearestToMax.stream().map(SpatialEntry3i::value).toList());

        // Box spanning full int range.
        var fullBox = new Box3i(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
                Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        assertEquals(4, index.inBox(fullBox).size());

        // Radius query around Integer.MIN_VALUE must clamp cleanly.
        var nearMinRadius = index.withinRadius(minCorner, 1.0);
        assertEquals(Set.of("min", "nearMin"),
                new HashSet<>(nearMinRadius.stream().map(SpatialEntry3i::value).toList()));

        // Partial removeBox at extreme boundary.
        assertEquals(2, index.removeBox(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
                Integer.MIN_VALUE + 7, Integer.MIN_VALUE + 7, Integer.MIN_VALUE + 7));
        assertEquals(2, index.size());
        assertNull(index.get(minCorner));
        assertNull(index.get(nearMin));
        assertEquals("max", index.get(maxCorner));
    }

    @Test
    void copyOnWriteSnapshotForkAndAccessorConsistency() {
        var index = new SpatialIndex3i<String>();
        var accessor = index.accessor();

        for (int i = 0; i < 80; i++) {
            index.put(i, i / 4, -i, "v" + i);
        }
        assertEquals("v10", accessor.get(10, 2, -10));
        assertNull(accessor.get(10, 2, -11));

        SpatialSnapshot3i<String> snap1 = index.snapshot();
        // Mutating index after snapshot triggers CoW and refreshes accessor automatically.
        index.put(10, 2, -10, "v10-updated");
        index.put(10, 2, -11, "v10-neighbor");
        index.remove(0, 0, 0);

        assertEquals("v10-updated", accessor.get(10, 2, -10));
        assertEquals("v10-neighbor", accessor.get(10, 2, -11));
        assertNull(accessor.get(0, 0, 0));

        // snap1 stays completely untouched.
        assertEquals(80, snap1.size());
        assertEquals("v10", snap1.get(10, 2, -10));
        assertNull(snap1.get(10, 2, -11));
        assertEquals("v0", snap1.get(0, 0, 0));

        // Two independent mutableCopies from snap1 stay isolated from each other and from snap1.
        SpatialIndex3i<String> forkA = snap1.mutableCopy();
        SpatialIndex3i<String> forkB = snap1.mutableCopy();
        forkA.put(10, 2, -10, "forkA");
        forkB.removeBox(0, 0, -20, 20, 20, 0);

        assertEquals("v10", snap1.get(10, 2, -10));
        assertEquals("forkA", forkA.get(10, 2, -10));
        assertNull(forkB.get(10, 2, -10));
        assertEquals(80, snap1.size());
        assertEquals(80, forkA.size());
        assertTrue(forkB.size() < 80);
    }

    @Test
    void concurrentSnapshotReadsWhileWriterMutates() throws Exception {
        var index = new SpatialIndex3i<Integer>();
        for (int i = 0; i < 500; i++) {
            index.put(i % 25, (i / 25) % 20, i / 500, i);
        }
        SpatialSnapshot3i<Integer> snap = index.snapshot();

        int readers = 4;
        ExecutorService pool = Executors.newFixedThreadPool(readers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int r = 0; r < readers; r++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    var acc = snap.accessor();
                    for (int round = 0; round < 50; round++) {
                        assertEquals(500, snap.size());
                        for (int i = 0; i < 500; i++) {
                            assertEquals(i, acc.get(i % 25, (i / 25) % 20, i / 500));
                        }
                        assertEquals(5, snap.kNearest(12, 10, 0, 5).size());
                    }
                    return null;
                }));
            }
            start.countDown();
            // Writer heavily mutates index concurrently.
            for (int i = 0; i < 500; i++) {
                index.put(i % 25, (i / 25) % 20, i / 500, -i - 1);
            }
            index.removeBox(0, 0, 0, 12, 10, 0);
            for (Future<?> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void changeSetApplyAndAtomicity() {
        var before = Map.of(
                new Point3i(0, 0, 0), "a",
                new Point3i(1, 2, 3), "b");
        var after = Map.of(
                new Point3i(1, 2, 3), "b2",
                new Point3i(-5, 4, 9), "c");
        ChangeSet<Point3i, String> changes = Diff.compare(before, after, Objects::equals);

        var index = SpatialSnapshot3i.build(before).mutableCopy();
        index.apply(changes);
        assertMatchesMap(index, after);

        // Re-applying the same change set fails atomically without mutating index.
        long versionBefore = index.version();
        assertThrows(IllegalArgumentException.class, () -> index.apply(changes));
        assertEquals(versionBefore, index.version());
        assertMatchesMap(index, after);
    }

    @Test
    void randomizedOracleComparison() {
        Random rng = new Random(20261225L);
        var index = new SpatialIndex3i<Integer>();
        var oracle = new HashMap<Point3i, Integer>();
        var accessor = index.accessor();

        for (int step = 0; step < 300; step++) {
            int op = rng.nextInt(100);
            if (op < 45) {
                // Clustered and scattered puts.
                int cluster = rng.nextBoolean() ? 24 : 200;
                int x = rng.nextInt(cluster * 2) - cluster;
                int y = rng.nextInt(cluster * 2) - cluster;
                int z = rng.nextInt(cluster * 2) - cluster;
                int val = rng.nextInt(1000);
                assertEquals(oracle.put(new Point3i(x, y, z), val), index.put(x, y, z, val));
            } else if (op < 60 && !oracle.isEmpty()) {
                // Single remove.
                var keys = new ArrayList<>(oracle.keySet());
                Point3i p = keys.get(rng.nextInt(keys.size()));
                assertEquals(oracle.remove(p), index.remove(p));
            } else if (op < 70) {
                // Remove box.
                Box3i box = randomBox(rng, 180);
                int expectedRemoved = 0;
                var it = oracle.keySet().iterator();
                while (it.hasNext()) {
                    Point3i p = it.next();
                    if (box.contains(p.x(), p.y(), p.z())) {
                        it.remove();
                        expectedRemoved++;
                    }
                }
                assertEquals(expectedRemoved, index.removeBox(box));
            } else if (op < 80) {
                // Box query.
                Box3i box = randomBox(rng, rng.nextBoolean() ? 40 : 400);
                var actual = new HashSet<>(index.inBox(box));
                var expected = new HashSet<SpatialEntry3i<Integer>>();
                oracle.forEach((p, v) -> {
                    if (box.contains(p.x(), p.y(), p.z())) expected.add(new SpatialEntry3i<>(p.x(), p.y(), p.z(), v));
                });
                assertEquals(expected, actual);
            } else if (op < 90) {
                // Sphere query.
                Point3i c = new Point3i(rng.nextInt(200) - 100, rng.nextInt(200) - 100, rng.nextInt(200) - 100);
                double radius = rng.nextBoolean() ? rng.nextInt(40) : rng.nextDouble() * 150.0;
                var actual = new HashSet<>(index.withinRadius(c, radius));
                var expected = new HashSet<SpatialEntry3i<Integer>>();
                oracle.forEach((p, v) -> {
                    if (exactWithinRadius(c, p, radius)) expected.add(new SpatialEntry3i<>(p.x(), p.y(), p.z(), v));
                });
                assertEquals(expected, actual);
            } else {
                // K-NN query (with/without radius & predicate).
                Point3i c = new Point3i(rng.nextInt(200) - 100, rng.nextInt(200) - 100, rng.nextInt(200) - 100);
                int k = rng.nextInt(12);
                double maxR = rng.nextBoolean() ? Double.POSITIVE_INFINITY : rng.nextDouble() * 120.0;
                Predicate<Integer> filter = rng.nextBoolean() ? null : v -> (v & 1) == 0;

                var actual = index.kNearest(c.x(), c.y(), c.z(), k, maxR, filter);
                var expected = oracleKNearest(oracle, c, k, maxR, filter);
                assertEquals(expected, actual);
            }

            if (step % 25 == 0) {
                // Periodically take a snapshot to exercise CoW paths and verify accessor.
                SpatialSnapshot3i<Integer> snap = index.snapshot();
                assertMatchesMap(snap, oracle);
                for (var e : oracle.entrySet()) {
                    assertEquals(e.getValue(), accessor.get(e.getKey()));
                }
            }
        }
        assertMatchesMap(index, oracle);
    }

    private static Box3i randomBox(Random rng, int halfExtent) {
        int x1 = rng.nextInt(halfExtent * 2) - halfExtent;
        int x2 = rng.nextInt(halfExtent * 2) - halfExtent;
        int y1 = rng.nextInt(halfExtent * 2) - halfExtent;
        int y2 = rng.nextInt(halfExtent * 2) - halfExtent;
        int z1 = rng.nextInt(halfExtent * 2) - halfExtent;
        int z2 = rng.nextInt(halfExtent * 2) - halfExtent;
        return new Box3i(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
    }

    private static boolean exactWithinRadius(Point3i c, Point3i p, double radius) {
        if (Double.isInfinite(radius)) return true;
        BigInteger dx = BigInteger.valueOf((long) c.x() - p.x());
        BigInteger dy = BigInteger.valueOf((long) c.y() - p.y());
        BigInteger dz = BigInteger.valueOf((long) c.z() - p.z());
        double d2 = dx.multiply(dx).add(dy.multiply(dy)).add(dz.multiply(dz)).doubleValue();
        return d2 <= radius * radius;
    }

    private static List<SpatialEntry3i<Integer>> oracleKNearest(Map<Point3i, Integer> oracle, Point3i c,
            int k, double maxR, Predicate<Integer> filter) {
        if (k == 0) return List.of();
        List<SpatialEntry3i<Integer>> list = new ArrayList<>();
        oracle.forEach((p, v) -> {
            if (filter != null && !filter.test(v)) return;
            if (!exactWithinRadius(c, p, maxR)) return;
            list.add(new SpatialEntry3i<>(p.x(), p.y(), p.z(), v));
        });
        Comparator<SpatialEntry3i<Integer>> cmp = Comparator
                .<SpatialEntry3i<Integer>, BigInteger>comparing(e -> {
                    BigInteger dx = BigInteger.valueOf((long) c.x() - e.x());
                    BigInteger dy = BigInteger.valueOf((long) c.y() - e.y());
                    BigInteger dz = BigInteger.valueOf((long) c.z() - e.z());
                    return dx.multiply(dx).add(dy.multiply(dy)).add(dz.multiply(dz));
                })
                .thenComparingInt(SpatialEntry3i::x)
                .thenComparingInt(SpatialEntry3i::y)
                .thenComparingInt(SpatialEntry3i::z);
        list.sort(cmp);
        return list.size() <= k ? list : list.subList(0, k);
    }

    private static <V> void assertMatchesMap(SpatialView3i<V> view, Map<Point3i, V> expected) {
        assertEquals(expected.size(), view.size());
        var seen = new HashMap<Point3i, V>();
        view.forEach((x, y, z, v) -> {
            assertNull(seen.put(new Point3i(x, y, z), v), "Duplicate point visited");
        });
        assertEquals(expected, seen);
    }
}
