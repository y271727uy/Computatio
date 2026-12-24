package com.y271727uy.computatio.api.dependency;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DependencyIndexTest {
    @Test
    void propagatesAlongReplacedDependencies() {
        DependencyIndex<String> index = new DependencyIndex<>();
        index.setDependencies("recipes", List.of("common"));
        index.setDependencies("machines", List.of("common"));
        index.setDependencies("advanced", List.of("machines"));
        assertEquals(Set.of("recipes", "machines", "advanced"), index.affectedBy("common"));
        assertEquals(Set.of("machines", "common"), index.allDependenciesOf("advanced"));
        assertEquals(List.of(List.of("machines"), List.of("advanced")), index.updateOrder(List.of("machines")));

        index.setDependencies("machines", List.of());
        assertEquals(Set.of("recipes"), index.affectedBy("common"));
        assertEquals(Set.of("advanced"), index.dependentsOf("machines"));
    }

    @Test
    void snapshotsAndCopiesAreIndependent() {
        DependencyIndex<String> index = new DependencyIndex<>();
        index.setDependencies("recipe", List.of("tag"));
        DependencySnapshot<String> old = index.snapshot();
        DependencyIndex<String> next = old.mutableCopy();
        next.setDependencies("recipe", List.of("other"));
        next.setDependencies("late", List.of("tag"));
        index.setDependencies("recipe", List.of());

        assertEquals(Set.of("recipe"), old.affectedBy("tag"));
        assertEquals(Set.of("tag"), old.dependenciesOf("recipe"));
        assertEquals(Set.of("late"), next.affectedBy("tag"));
        assertEquals(Set.of("recipe"), next.snapshot().affectedBy("other"));
        assertTrue(index.nodes().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> old.dependentsOf("tag").clear());
    }

    @Test
    void agreesWithTransitiveClosureUnderEdits() {
        Random random = new Random(3);
        for (int sample = 0; sample < 200; sample++) {
            int n = 1 + random.nextInt(15);
            DependencyIndex<Integer> edited = new DependencyIndex<>();
            boolean[][] reach = new boolean[n][n];
            for (int edit = 0; edit < 2 * n; edit++) {
                int node = random.nextInt(n);
                List<Integer> targets = random.ints(random.nextInt(4), 0, n).boxed().toList();
                edited.setDependencies(node, targets);
                if (random.nextInt(8) == 0) edited = edited.snapshot().mutableCopy();
                reach[node] = new boolean[n];
                for (int target : targets) reach[node][target] = true;
            }
            DependencyView<Integer> index = sample % 2 == 0 ? edited : edited.snapshot();
            for (int k = 0; k < n; k++) for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
                reach[i][j] |= reach[i][k] && reach[k][j];
            }

            Set<Integer> cyclic = new HashSet<>();
            index.cycles().forEach(cyclic::addAll);
            for (int i = 0; i < n; i++) {
                assertEquals(reach[i][i], cyclic.contains(i));
                for (int j = 0; j < n; j++) {
                    assertEquals(reach[i][j], index.dependsOn(i, j));
                    if (reach[i][j]) assertTrue(index.nodes().containsAll(List.of(i, j)));
                }
            }

            Set<Integer> changed = new HashSet<>(random.ints(1 + random.nextInt(2), 0, n).boxed().toList());
            Set<Integer> affected = new HashSet<>();
            for (int i = 0; i < n; i++) for (int c : changed) if (reach[i][c] && !changed.contains(i)) affected.add(i);
            assertEquals(affected, index.affectedByAny(changed));

            List<List<Integer>> order = index.updateOrder(changed);
            List<Integer> flat = new ArrayList<>();
            order.forEach(flat::addAll);
            Set<Integer> region = new HashSet<>(affected);
            region.addAll(changed);
            assertEquals(region.size(), flat.size());
            assertEquals(region, new HashSet<>(flat));
            for (int early = 0; early < order.size(); early++) {
                for (int a : order.get(early)) {
                    for (int b : order.get(early)) assertTrue(a == b || reach[a][b]);
                    for (int late = early + 1; late < order.size(); late++) {
                        for (int b : order.get(late)) assertFalse(reach[a][b], "a group must follow its dependencies");
                    }
                }
            }
        }
    }
}
