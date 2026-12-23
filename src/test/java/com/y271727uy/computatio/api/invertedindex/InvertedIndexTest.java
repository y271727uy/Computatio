package com.y271727uy.computatio.api.invertedindex;

import static org.junit.jupiter.api.Assertions.*;

import com.y271727uy.computatio.api.diff.Diff;
import com.y271727uy.computatio.api.multisetindex.FeatureMultiset;
import com.y271727uy.computatio.api.multisetindex.IncrementalMultisetIndex;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/** The static and both incremental indexes against plain scans. */
class InvertedIndexTest {
    private record Item(int id, List<Integer> keys) { }

    @Test
    void staticIndexAgreesWithScan() {
        Random random = new Random(1);
        for (int sample = 0; sample < 200; sample++) {
            List<Item> items = new ArrayList<>(randomState(random, random.nextInt(200)).values());
            InvertedIndex<Integer, Item> index = InvertedIndex.build(items, Item::keys);
            assertEquals(items.size(), index.size());
            List<Integer> some = randomKeys(random), other = randomKeys(random);
            int key = random.nextInt(10);
            assertEquals(scan(items, item -> item.keys().contains(key)), index.lookup(key));
            assertEquals(index.lookup(key).size(), index.count(key));
            assertEquals(scan(items, item -> item.keys().containsAll(some)), index.intersect(some));
            assertEquals(scan(items, item -> some.stream().anyMatch(item.keys()::contains)), index.union(some));
            assertEquals(scan(items, item -> item.keys().containsAll(some)
                    && other.stream().noneMatch(item.keys()::contains)), index.difference(some, other));
            List<Item> visited = new ArrayList<>();
            index.forEachMatch(some, other, visited::add);
            assertEquals(index.difference(some, other), visited);
            Set<Integer> keys = new HashSet<>();
            items.forEach(item -> keys.addAll(item.keys()));
            assertEquals(keys, index.keys());
        }
    }

    @Test
    void incrementalIndexesAgreeWithScanAndKeepSnapshots() {
        Random random = new Random(2);
        for (int sample = 0; sample < 30; sample++) {
            Map<Integer, Item> state = randomState(random, 100);
            var inverted = IncrementalInvertedIndex.build(state, Item::keys);
            var multiset = IncrementalMultisetIndex.build(state, item -> features(item.keys()));
            for (int step = 0; step < 20; step++) {
                Map<Integer, Item> next = new LinkedHashMap<>(state);
                for (int edit = random.nextInt(6); edit > 0; edit--) {
                    int id = random.nextInt(120);
                    if (random.nextInt(3) == 0) next.remove(id);
                    else next.put(id, new Item(id, randomKeys(random)));
                }
                var changes = Diff.compare(state, next);
                var oldInverted = inverted;
                var oldMultiset = multiset;
                inverted = inverted.apply(changes);
                multiset = multiset.apply(changes);
                if (random.nextInt(5) == 0) {
                    inverted = inverted.compact();
                    multiset = multiset.compact();
                    assertEquals(0, inverted.deltaSize() + inverted.hiddenSize());
                    assertEquals(next.size(), multiset.baseSize());
                }
                check(random, state, oldInverted, oldMultiset);
                check(random, next, inverted, multiset);
                state = next;
            }
        }
    }

    @Test
    void rejectsChangesThatDoNotFit() {
        var index = IncrementalInvertedIndex.build(Map.of(1, "a"), List::of);
        var add = Diff.compare(Map.<Integer, String>of(), Map.of(1, "b"));
        var remove = Diff.compare(Map.of(2, "b"), Map.<Integer, String>of());
        assertThrows(IllegalArgumentException.class, () -> index.apply(add));
        assertThrows(IllegalArgumentException.class, () -> index.apply(remove));
        assertEquals(List.of("a"), index.lookup("a"));
    }

    private static void check(Random random, Map<Integer, Item> state,
            IncrementalInvertedIndex<Integer, Integer, Item> inverted, IncrementalMultisetIndex<Integer, Item> multiset) {
        List<Integer> some = randomKeys(random), other = randomKeys(random);
        assertEquals(state.size(), inverted.size());
        assertEquals(state.size(), multiset.size());
        for (int id = 0; id < 120; id++) {
            assertEquals(state.get(id), inverted.get(id));
            assertEquals(state.get(id), multiset.get(id));
        }
        int key = random.nextInt(10);
        assertSame(state, item -> item.keys().contains(key), inverted.lookup(key));
        assertSame(state, item -> item.keys().containsAll(some), inverted.intersect(some));
        assertSame(state, item -> some.stream().anyMatch(item.keys()::contains), inverted.union(some));
        assertSame(state, item -> item.keys().containsAll(some)
                && other.stream().noneMatch(item.keys()::contains), inverted.difference(some, other));

        Map<Integer, Item> all = new LinkedHashMap<>(), byKeys = new LinkedHashMap<>(), byStock = new LinkedHashMap<>();
        inverted.forEach(all::put);
        assertEquals(state, all);
        inverted.forEachMatch(some, other, byKeys::put);
        assertEquals(new HashSet<>(inverted.difference(some, other)), new HashSet<>(byKeys.values()));
        multiset.forEachMatch(features(some), item -> true, byStock::put);
        byKeys.putAll(byStock);
        byKeys.forEach((id, item) -> assertEquals(item, state.get(id)));

        Predicate<Item> odd = item -> item.id() % 2 == 1;
        Predicate<Item> matches = item -> some.containsAll(item.keys()) && odd.test(item);
        assertSame(state, matches, multiset.findAll(features(some), odd));
        Item any = multiset.findAny(features(some), odd);
        if (any == null) assertTrue(state.values().stream().noneMatch(matches));
        else assertTrue(matches.test(any) && any.equals(state.get(any.id())));
    }

    private static void assertSame(Map<Integer, Item> state, Predicate<Item> expected, List<Item> actual) {
        List<Item> scanned = scan(state.values(), expected);
        assertEquals(scanned.size(), actual.size());
        assertEquals(new HashSet<>(scanned), new HashSet<>(actual));
    }

    private static List<Item> scan(Iterable<Item> items, Predicate<Item> predicate) {
        List<Item> found = new ArrayList<>();
        for (Item item : items) if (predicate.test(item)) found.add(item);
        return found;
    }

    private static Map<Integer, Item> randomState(Random random, int size) {
        Map<Integer, Item> state = new LinkedHashMap<>();
        for (int id = 0; id < size; id++) state.put(id, new Item(id, randomKeys(random)));
        return state;
    }

    /** Zero to four keys, possibly repeated. */
    private static List<Integer> randomKeys(Random random) {
        return random.ints(random.nextInt(5), 0, 10).boxed().toList();
    }

    private static FeatureMultiset features(List<Integer> keys) {
        FeatureMultiset result = new FeatureMultiset();
        for (int key : Set.copyOf(keys)) result.set(key, 1);
        return result;
    }
}
