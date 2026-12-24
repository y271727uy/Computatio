package com.y271727uy.computatio.api.versionedindex;

import static org.junit.jupiter.api.Assertions.*;

import com.y271727uy.computatio.api.diff.Diff;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VersionedIndexTest {
    @Test
    void onlyChangedKeysGetANewVersion() {
        var first = VersionedIndex.build(Map.of("A", "a", "B", "b", "C", "c"));
        var second = first.update(Map.of("A", "A", "B", "x", "D", "d"), String::equalsIgnoreCase);
        assertEquals(first.version(), second.versionOf("A"));
        assertEquals("a", second.get("A"), "an equal value is not replaced");
        assertEquals(second.version(), second.versionOf("B"));
        assertEquals(second.version(), second.versionOf("D"));
        assertEquals(0, second.versionOf("C"));
        assertTrue(second.version() > first.version());
        assertEquals(Set.of("B", "D"), second.changedSince(first.version()).updated());
        assertEquals(Set.of("C"), second.changedSince(first.version()).removed());
        assertTrue(second.changedSince(second.version()).isEmpty());
        assertEquals("c", first.get("C"));
        assertSame(second, second.update(second.asMap(), Object::equals));
    }

    @Test
    void abandonedUpdatesAndReturningKeysNeverReuseAVersion() {
        var base = VersionedIndex.build(Map.of("B", 1));
        var abandoned = base.update(Map.of("B", 2), Object::equals);
        var retried = base.update(Map.of("B", 3), Object::equals);
        assertNotEquals(abandoned.versionOf("B"), retried.versionOf("B"));
        assertThrows(IllegalArgumentException.class, () -> retried.changedSince(abandoned.version()));

        var back = retried.update(Map.of(), Object::equals).update(Map.of("B", 3), Object::equals);
        assertTrue(back.versionOf("B") > retried.versionOf("B"));
        assertEquals(Set.of("B"), back.changedSince(retried.version()).updated());
        assertEquals(Set.of(), back.changedSince(retried.version()).removed());
        assertNotEquals(base.versionOf("B"), VersionedIndex.build(Map.of("B", 9)).versionOf("B"));
    }

    @Test
    void rejectsChangesThatDoNotFit() {
        var index = VersionedIndex.build(Map.of("A", 1));
        assertThrows(IllegalArgumentException.class, () -> index.apply(Diff.compare(Map.of(), Map.of("A", 2))));
        assertThrows(IllegalArgumentException.class, () -> index.apply(Diff.compare(Map.of("B", 1), Map.of())));
    }

    /** Against a log of the keys touched by every step, with older history dropped now and then. */
    @Test
    void changedSinceAgreesWithTheLog() {
        Random random = new Random(8);
        for (int sample = 0; sample < 50; sample++) {
            Map<Integer, Integer> state = randomState(random);
            var index = VersionedIndex.build(state);
            Map<Integer, Long> lastChange = new HashMap<>();
            for (int key : state.keySet()) lastChange.put(key, index.version());
            List<Long> versions = new ArrayList<>(List.of(index.version()));
            for (int step = 0; step < 30; step++) {
                Map<Integer, Integer> next = new HashMap<>(state);
                randomState(random).forEach((key, value) -> {
                    if (value == 0) next.remove(key);
                    else if (value == 1) next.put(key, random.nextInt(4));
                });
                var changes = Diff.compare(state, next);
                index = index.apply(changes);
                for (int key : changes.keys()) lastChange.put(key, index.version());
                if (!changes.isEmpty()) versions.add(index.version());
                state = next;

                if (random.nextInt(6) == 0) {
                    int keep = random.nextInt(versions.size());
                    index = index.forgetBefore(versions.get(keep));
                    for (long dropped : versions.subList(0, keep)) {
                        var current = index;
                        assertThrows(IllegalArgumentException.class, () -> current.changedSince(dropped));
                    }
                    versions = new ArrayList<>(versions.subList(keep, versions.size()));
                }
                assertEquals(versions.get(0), index.oldestVersion());
                assertEquals(state, index.asMap());
                for (int key = 0; key < 20; key++) {
                    assertEquals(state.containsKey(key) ? lastChange.get(key) : 0L, index.versionOf(key));
                }
                for (long since : versions) {
                    Set<Integer> updated = new HashSet<>(), removed = new HashSet<>();
                    for (var change : lastChange.entrySet()) {
                        if (change.getValue() > since) {
                            (state.containsKey(change.getKey()) ? updated : removed).add(change.getKey());
                        }
                    }
                    assertEquals(updated, index.changedSince(since).updated());
                    assertEquals(removed, index.changedSince(since).removed());
                }
            }
        }
    }

    private static Map<Integer, Integer> randomState(Random random) {
        Map<Integer, Integer> state = new HashMap<>();
        for (int key = 0; key < 20; key++) if (random.nextInt(3) == 0) state.put(key, random.nextInt(4));
        return state;
    }
}
