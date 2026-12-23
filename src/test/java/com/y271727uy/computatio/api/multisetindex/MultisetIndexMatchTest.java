package com.y271727uy.computatio.api.multisetindex;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class MultisetIndexMatchTest {
    private record Entry(int id, int[] amounts) { }

    /** Every query must agree with a plain scan; 1500 featureless values also exercise the parallel fallback. */
    @Test
    void agreesWithLinearScan() {
        Random random = new Random(42);
        for (int featureless : new int[] {0, 5, 1500}) {
            List<Entry> entries = randomEntries(random, 300, featureless);
            MultisetIndex<Entry> index = MultisetIndex.build(entries, entry -> features(entry.amounts()));
            Predicate<Entry> predicate = entry -> entry.id() % 3 != 0;
            for (int query = 0; query < 50; query++) {
                int[] stock = new int[8];
                for (int key = 0; key < stock.length; key++) stock[key] = random.nextInt(4);
                List<Entry> expected = entries.stream()
                        .filter(entry -> fits(entry.amounts(), stock)).filter(predicate).toList();

                FeatureMultiset available = features(stock);
                List<Entry> all = index.findAll(available, predicate);
                List<Entry> visited = new ArrayList<>();
                Thread caller = Thread.currentThread();
                index.forEachMatch(available, predicate, entry -> {
                    assertSame(caller, Thread.currentThread());
                    visited.add(entry);
                });

                assertEquals(expected, index.findAllInOrder(available, predicate));
                assertEquals(all, visited);
                assertEquals(expected.size(), all.size());
                assertEquals(new HashSet<>(expected), new HashSet<>(all));
            }
        }
    }

    @Test
    void resultListsAreUnmodifiable() {
        Entry entry = new Entry(0, new int[] {1});
        MultisetIndex<Entry> index = MultisetIndex.build(List.of(entry), value -> features(value.amounts()));
        FeatureMultiset available = features(1);

        assertThrows(UnsupportedOperationException.class, () -> index.findAll(available, value -> true).clear());
        assertThrows(UnsupportedOperationException.class, () -> index.findAllInOrder(available, value -> true).clear());
    }

    @Test
    void keysAreSortedAndDetached() {
        FeatureMultiset multiset = new FeatureMultiset().add(9, 1).add(2, 1).add(5, 1);
        multiset.keys()[0] = 100;
        assertArrayEquals(new int[] {2, 5, 9}, multiset.keys());
    }

    private static List<Entry> randomEntries(Random random, int indexed, int featureless) {
        List<Entry> entries = new ArrayList<>();
        for (int id = 0; id < indexed + featureless; id++) {
            int[] amounts = new int[8];
            if (id < indexed) {
                for (int i = 0; i < 3; i++) amounts[random.nextInt(amounts.length)] = 1 + random.nextInt(2);
            }
            entries.add(new Entry(id, amounts));
        }
        java.util.Collections.shuffle(entries, random);
        return entries;
    }

    private static boolean fits(int[] required, int[] stock) {
        for (int key = 0; key < required.length; key++) if (required[key] > stock[key]) return false;
        return true;
    }

    private static FeatureMultiset features(int... amounts) {
        FeatureMultiset result = new FeatureMultiset();
        for (int key = 0; key < amounts.length; key++) if (amounts[key] > 0) result.set(key, amounts[key]);
        return result;
    }
}
