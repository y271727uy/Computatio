package com.y271727uy.computatio.algorithm.invertedindex;

import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Immutable inverted index. Values are numbered in supply order and every key holds the ascending numbers of its
 * values, so all queries report matches in supply order.
 */
public final class PostingIndex<K, V> {
    private static final int[] NONE = new int[0];

    private final List<V> values;
    private final Map<K, int[]> postings;

    private PostingIndex(List<V> values, Map<K, int[]> postings) {
        this.values = values;
        this.postings = postings;
    }

    public static <K, V> PostingIndex<K, V> build(Collection<? extends V> source,
            Function<? super V, ? extends Iterable<? extends K>> keys) {
        List<V> values = new ArrayList<>(source.size());
        Map<K, IntArrayList> building = new HashMap<>();
        for (V value : source) {
            int number = values.size();
            values.add(Objects.requireNonNull(value, "value"));
            for (K key : keys.apply(value)) {
                IntArrayList posting = building.computeIfAbsent(key, ignored -> new IntArrayList(2));
                // A value may name a key twice; its number is then already the last one.
                if (posting.isEmpty() || posting.getInt(posting.size() - 1) != number) posting.add(number);
            }
        }
        Map<K, int[]> postings = new HashMap<>(building.size() * 2);
        building.forEach((key, posting) -> postings.put(key, posting.toIntArray()));
        return new PostingIndex<>(values, postings);
    }

    public int size() { return values.size(); }

    public int keyCount() { return postings.size(); }

    public Set<K> keys() { return Collections.unmodifiableSet(postings.keySet()); }

    public int count(K key) { return posting(key).length; }

    public void forEachUnder(K key, Consumer<? super V> consumer) {
        for (int number : posting(key)) consumer.accept(values.get(number));
    }

    /** Values under any of {@code keys}. */
    public void forEachUnderAny(Collection<? extends K> keys, Consumer<? super V> consumer) {
        BitSet matches = union(keys);
        for (int i = matches.nextSetBit(0); i >= 0; i = matches.nextSetBit(i + 1)) consumer.accept(values.get(i));
    }

    /**
     * Values under every key of {@code allOf} and no key of {@code noneOf}; an empty {@code allOf} admits every value.
     * Candidates come from the shortest posting and are looked up in the others from short to long.
     */
    public void forEachMatching(Collection<? extends K> allOf, Collection<? extends K> noneOf,
            Consumer<? super V> consumer) {
        List<int[]> required = new ArrayList<>(allOf.size());
        for (K key : allOf) {
            int[] posting = posting(key);
            if (posting.length == 0) return;
            required.add(posting);
        }
        required.sort(Comparator.comparingInt(posting -> posting.length));
        BitSet excluded = noneOf.isEmpty() ? null : union(noneOf);
        int[] candidates = required.isEmpty() ? null : required.get(0);
        int count = candidates == null ? values.size() : candidates.length;
        int[] from = new int[required.size()];
        next:
        for (int i = 0; i < count; i++) {
            int number = candidates == null ? i : candidates[i];
            for (int r = 1; r < from.length; r++) {
                int[] posting = required.get(r);
                int at = Arrays.binarySearch(posting, from[r], posting.length, number);
                from[r] = at >= 0 ? at : -at - 1;
                if (from[r] == posting.length && at < 0) return;
                if (at < 0) continue next;
            }
            if (excluded == null || !excluded.get(number)) consumer.accept(values.get(number));
        }
    }

    private BitSet union(Collection<? extends K> keys) {
        BitSet matches = new BitSet(values.size());
        for (K key : keys) for (int number : posting(key)) matches.set(number);
        return matches;
    }

    private int[] posting(K key) {
        return postings.getOrDefault(key, NONE);
    }
}
