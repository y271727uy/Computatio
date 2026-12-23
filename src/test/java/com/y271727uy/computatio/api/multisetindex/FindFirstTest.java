package com.y271727uy.computatio.api.multisetindex;

import static org.junit.jupiter.api.Assertions.*;

import com.y271727uy.computatio.api.diff.Diff;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class FindFirstTest {
    private record Recipe(int id, Set<Integer> keys, int version) { }

    private static final Comparator<Recipe> BY_ID = Comparator.comparingInt(Recipe::id);

    /** Featureless counts on both sides of the parallel threshold, through random updates and compaction. */
    @Test
    void agreesWithScanWhateverTheHistory() {
        Random random = new Random(11);
        for (int featureless : new int[] {3, 1500}) {
            Map<Integer, Recipe> state = new LinkedHashMap<>();
            for (int id = 0; id < 200 + featureless; id++) {
                state.put(id, new Recipe(id, id < featureless ? Set.of() : randomKeys(random), 0));
            }
            var index = IncrementalMultisetIndex.build(state, recipe -> features(recipe.keys()));
            for (int step = 1; step <= 60; step++) {
                Map<Integer, Recipe> next = new LinkedHashMap<>(state);
                for (int edit = 0; edit < 5; edit++) {
                    int id = random.nextInt(200 + featureless);
                    if (random.nextInt(4) == 0) next.remove(id);
                    else next.put(id, new Recipe(id, randomKeys(random), step));
                }
                index = index.apply(Diff.compare(state, next));
                state = next;
                Set<Integer> stock = randomKeys(random);
                int modulus = 1 + random.nextInt(400);
                Predicate<Recipe> predicate = recipe -> recipe.id() % modulus == modulus - 1;
                Recipe expected = scan(state.values(), stock, predicate);
                FeatureMultiset available = features(stock);
                assertEquals(expected, index.findFirst(available, predicate, BY_ID));
                assertEquals(expected, index.compact().findFirst(available, predicate, BY_ID));
                assertEquals(expected, MultisetIndex.build(state.values(), recipe -> features(recipe.keys()))
                        .findFirst(available, predicate, BY_ID));
            }
        }
    }

    @Test
    void modifyingTheWinnerDoesNotHandTheMatchToAnotherValue() {
        Recipe a = new Recipe(1, Set.of(1), 0), b = new Recipe(2, Set.of(1), 0), changed = new Recipe(1, Set.of(1), 1);
        var before = IncrementalMultisetIndex.build(Map.of(1, a, 2, b), recipe -> features(recipe.keys()));
        var after = before.apply(Diff.compare(Map.of(1, a, 2, b), Map.of(1, changed, 2, b)));
        FeatureMultiset available = features(Set.of(1));
        assertEquals(a, before.findFirst(available, recipe -> true, BY_ID));
        assertEquals(changed, after.findFirst(available, recipe -> true, BY_ID));
        assertEquals(changed, after.compact().findFirst(available, recipe -> true, BY_ID));
        assertNull(after.findFirst(features(Set.of()), recipe -> true, BY_ID));
    }

    @Test
    void testsOnlyCandidatesThatPrecedeTheBestMatch() {
        Map<Integer, Recipe> recipes = new LinkedHashMap<>();
        for (int id = 0; id < 100; id++) recipes.put(id, new Recipe(id, Set.of(1), 0));
        var index = IncrementalMultisetIndex.build(recipes, recipe -> features(recipe.keys()));
        Set<Integer> tested = new HashSet<>();
        index.findFirst(features(Set.of(1)), recipe -> tested.add(recipe.id()), BY_ID);
        assertEquals(Set.of(0), tested);
    }

    @Test
    void optionsReachBothLayers() {
        Map<Integer, Recipe> recipes = new LinkedHashMap<>();
        for (int id = 0; id < 1500; id++) recipes.put(id, new Recipe(id, Set.of(), 0));
        Map<Integer, Recipe> next = new LinkedHashMap<>(recipes);
        for (int id = 1500; id < 3000; id++) next.put(id, new Recipe(id, Set.of(), 0));
        next.put(3000, new Recipe(3000, Set.of(7), 0));
        Map<Integer, FeatureCounts> counts = new LinkedHashMap<>();
        var index = IncrementalMultisetIndex.build(recipes, recipe -> features(recipe.keys()),
                MultisetIndex.Options.<Recipe>defaults().supportsParallel(recipe -> false)
                        .onFeatureCountTable((recipe, table) -> counts.put(recipe.id(), table))
                        .fallbackComparator(BY_ID.reversed())).apply(Diff.compare(recipes, next));

        assertEquals(Set.of(3000), counts.keySet());
        assertTrue(counts.get(3000).matches(features(Set.of(7))));
        assertFalse(counts.get(3000).matches(features(Set.of())));

        FeatureMultiset available = features(Set.of());
        Set<Thread> threads = ConcurrentHashMap.newKeySet();
        Predicate<Recipe> none = recipe -> {
            threads.add(Thread.currentThread());
            return false;
        };
        index.findAny(available, none);
        index.findAll(available, none);
        index.findFirst(available, none, BY_ID);
        assertEquals(Set.of(Thread.currentThread()), threads);

        List<Recipe> all = index.findAll(available, recipe -> true);
        assertEquals(1499, all.get(0).id(), "the comparator orders the base");
        assertEquals(2999, all.get(1500).id(), "and the delta on its own");
    }

    private static Recipe scan(Collection<Recipe> recipes, Set<Integer> stock, Predicate<Recipe> predicate) {
        return recipes.stream().filter(recipe -> stock.containsAll(recipe.keys())).filter(predicate)
                .min(BY_ID).orElse(null);
    }

    private static Set<Integer> randomKeys(Random random) {
        Set<Integer> keys = new HashSet<>();
        for (int i = random.nextInt(6); i > 0; i--) keys.add(random.nextInt(8));
        return keys;
    }

    private static FeatureMultiset features(Set<Integer> keys) {
        FeatureMultiset result = new FeatureMultiset();
        for (int key : keys) result.set(key, 1);
        return result;
    }
}
