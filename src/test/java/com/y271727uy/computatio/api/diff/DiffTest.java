package com.y271727uy.computatio.api.diff;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class DiffTest {
    @Test
    void classifiesEveryKey() {
        Map<String, Integer> previous = Map.of("A", 1, "D", 1, "E", 1);
        Map<String, Integer> current = Map.of("A", 1, "D", 2, "G", 1);
        ChangeSet<String, Integer> changes = Diff.compare(previous, current);
        assertEquals(Map.of("G", 1), changes.added());
        assertEquals(Map.of("E", 1), changes.removed());
        assertEquals(Map.of("D", 2), changes.modified());
        assertEquals(Map.of("D", 1), changes.replaced());
        assertEquals(3, changes.size());

        List<String> unchanged = new ArrayList<>();
        Diff.visit(previous, current, Object::equals, new Diff.Visitor<String, Integer>() {
            @Override public void unchanged(String key, Integer before, Integer after) { unchanged.add(key); }
        });
        assertEquals(List.of("A"), unchanged);
    }

    @Test
    void matchesCollectionsByIdWithCustomEquality() {
        ChangeSet<Character, String> changes = Diff.compare(List.of("a1", "b1"), List.of("A2", "a3", "b1"),
                value -> value.charAt(0), String::equalsIgnoreCase);
        assertEquals(Map.of('A', "A2"), changes.added());
        assertEquals(Map.of('a', "a3"), changes.modified());
        assertTrue(Diff.compare(List.of("x"), List.of("X"), value -> 0, String::equalsIgnoreCase).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> Diff.compare(List.of("a", "a"), List.of(), value -> value, Object::equals));
    }

    @Test
    void composedChangesEqualTheDirectDifference() {
        Random random = new Random(7);
        for (int sample = 0; sample < 500; sample++) {
            Map<Integer, Integer> a = state(random), b = state(random), c = state(random);
            ChangeSet<Integer, Integer> composed =
                    Diff.compare(a, b).then(Diff.compare(b, c), Object::equals);
            ChangeSet<Integer, Integer> direct = Diff.compare(a, c);
            assertEquals(direct.added(), composed.added());
            assertEquals(direct.removed(), composed.removed());
            assertEquals(direct.modified(), composed.modified());
            assertEquals(direct.replaced(), composed.replaced());
            assertEquals(c, direct.applyTo(a));
            assertEquals(a, direct.inverse().applyTo(c));
            assertEquals(direct.size(), direct.keys().size());
        }
    }

    @Test
    void rejectsChangesThatDoNotFollow() {
        ChangeSet<String, Integer> add = Diff.compare(Map.of(), Map.of("A", 1));
        assertThrows(IllegalArgumentException.class, () -> add.then(add, Object::equals));
        assertThrows(IllegalArgumentException.class, () -> add.applyTo(Map.of("A", 1)));
        assertThrows(IllegalArgumentException.class, () -> add.inverse().applyTo(Map.of()));
    }

    private static Map<Integer, Integer> state(Random random) {
        Map<Integer, Integer> state = new HashMap<>();
        for (int key = 0; key < 10; key++) if (random.nextBoolean()) state.put(key, random.nextInt(3));
        return state;
    }
}
