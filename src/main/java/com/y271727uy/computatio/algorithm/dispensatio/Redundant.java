package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Leaves out processes that another one can always stand in for: it needs no more of anything to begin with, leaves
 * no less of anything behind, and costs no more. So neither the cheapest cost nor whether there is a solution changes,
 * and it does not matter whether something that is needed again and again is written as returned or as yielded anew.
 */
final class Redundant {
    // Compares each process with a few others only, so that many similar ones do not take long.
    private static final int MAX_COMPARED = 8;

    private Redundant() {
    }

    /** The processes worth keeping, in the same order. Only those that involve the same nodes are compared. */
    static List<Integer> without(Model<?, ?> model, List<Integer> processes) {
        long[] involved = new long[processes.size()];
        for (int k = 0; k < involved.length; k++) involved[k] = involved(model.processes.get(processes.get(k)));
        // Usually most of them are the only one of their kind.
        long[] sorted = involved.clone();
        Arrays.sort(sorted);
        boolean any = false;
        int kinds = 0;
        for (int k = 0; k < sorted.length; k++) {
            if (kinds > 0 && sorted[kinds - 1] == sorted[k]) any = true;
            else sorted[kinds++] = sorted[k];
        }
        if (!any) return processes;
        var alike = new ArrayList<List<Integer>>(Collections.nCopies(kinds, null));
        boolean[] dropped = new boolean[model.processes.size()];
        int count = 0;
        for (int i = 0; i < involved.length; i++) {
            int kind = Arrays.binarySearch(sorted, 0, kinds, involved[i]);
            var kept = alike.get(kind);
            if (kept == null) {
                alike.set(kind, kept = new ArrayList<>(1));
                kept.add(processes.get(i));
                continue;
            }
            int p = processes.get(i);
            var process = model.processes.get(p);
            for (int k = 0; k < kept.size() && !dropped[p]; k++) dropped[p] = replaces(model.processes.get(kept.get(k)), process);
            if (dropped[p]) {
                count++;
                continue;
            }
            for (int k = kept.size() - 1; k >= 0; k--) if (replaces(process, model.processes.get(kept.get(k)))) {
                dropped[kept.remove(k)] = true;
                count++;
            }
            if (kept.size() < MAX_COMPARED) kept.add(p);
        }
        if (count == 0) return processes;
        var result = new ArrayList<Integer>(processes.size() - count);
        for (int p : processes) if (!dropped[p]) result.add(p);
        return result;
    }

    /** Equal for processes with the same nodes. If others happen to be equal too, comparing them tells. */
    private static long involved(Model.Process process) {
        long sum = 0;
        int[][] options = process.options();
        for (int s = 0; s < options.length; s++) {
            if (options[s].length == 1) {
                boolean first = true;
                for (int before = 0; before < s; before++) first &= options[before].length != 1 || options[before][0] != options[s][0];
                if (first) sum += mix(options[s][0] * 4L + 1);
                continue;
            }
            long choice = 0;
            for (int option : options[s]) choice += mix(option * 4L + 2);
            sum += mix(choice);
        }
        for (int output : process.outputs()) sum += mix(output * 4L + 3);
        return sum;
    }

    private static long mix(long value) {
        value = (value ^ value >>> 30) * 0xbf58476d1ce4e5b9L;
        value = (value ^ value >>> 27) * 0x94d049bb133111ebL;
        return value ^ value >>> 31;
    }

    static boolean replaces(Model.Process a, Model.Process b) {
        if (a.priority() < b.priority() || a.cost() > b.cost() || !choices(a, b)) return false;
        for (int s = 0; s < a.needs().length; s++) if (a.options()[s].length == 1 && !suits(a, b, a.options()[s][0])) return false;
        // Whatever only b needs is saved, but it may also leave more of it.
        for (int output : b.outputs()) if (!suits(a, b, output)) return false;
        return true;
    }

    private static boolean suits(Model.Process a, Model.Process b, int node) {
        var needed = need(a, node);
        var other = need(b, node);
        return needed.compareTo(other) <= 0 && yielded(a, node).subtract(needed).compareTo(yielded(b, node).subtract(other)) >= 0;
    }

    /** Whether the inputs with a choice match one to one, with the same options and no larger needs. */
    private static boolean choices(Model.Process a, Model.Process b) {
        boolean[] taken = new boolean[b.needs().length];
        int left = 0;
        for (int[] options : b.options()) if (options.length != 1) left++;
        for (int s = 0; s < a.needs().length; s++) {
            if (a.options()[s].length == 1) continue;
            int match = -1;
            for (int t = 0; t < taken.length && match < 0; t++) {
                if (!taken[t] && same(a.options()[s], b.options()[t]) && a.needs()[s].compareTo(b.needs()[t]) <= 0) match = t;
            }
            if (match < 0) return false;
            taken[match] = true;
            left--;
        }
        return left == 0;
    }

    private static boolean same(int[] a, int[] b) {
        if (a.length != b.length) return false;
        for (int x : a) {
            boolean found = false;
            for (int y : b) found |= x == y;
            if (!found) return false;
        }
        return true;
    }

    private static PlannerAmount need(Model.Process process, int node) {
        var sum = PlannerAmount.ZERO;
        for (int s = 0; s < process.needs().length; s++) {
            if (process.options()[s].length == 1 && process.options()[s][0] == node) sum = sum.add(process.needs()[s]);
        }
        return sum;
    }

    private static PlannerAmount yielded(Model.Process process, int node) {
        var sum = PlannerAmount.ZERO;
        for (int o = 0; o < process.outputs().length; o++) if (process.outputs()[o] == node) sum = sum.add(process.yields()[o]);
        return sum;
    }
}
