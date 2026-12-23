package com.y271727uy.computatio.api.invertedindex;

import com.y271727uy.computatio.algorithm.invertedindex.PostingIndex;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Immutable map from each key to the values that name it. Every query returns an unmodifiable list in the order the
 * values were passed to {@link #build}. Unknown keys have no values.
 */
public final class InvertedIndex<K, V> {
    private final PostingIndex<K, V> index;

    private InvertedIndex(PostingIndex<K, V> index) {
        this.index = index;
    }

    /** {@code keys} gives the keys of one value; repeated keys count once. */
    public static <K, V> InvertedIndex<K, V> build(Collection<? extends V> values,
            Function<? super V, ? extends Iterable<? extends K>> keys) {
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(keys, "keys");
        return new InvertedIndex<>(PostingIndex.<K, V>build(values, keys));
    }

    /** Values under {@code key}. */
    public List<V> lookup(K key) {
        return collect(out -> index.forEachUnder(key, out));
    }

    /** Values under every key; all values when {@code keys} is empty. */
    public List<V> intersect(Collection<? extends K> keys) {
        return difference(keys, List.of());
    }

    /** Values under at least one key. */
    public List<V> union(Collection<? extends K> keys) {
        Objects.requireNonNull(keys, "keys");
        return collect(out -> index.forEachUnderAny(keys, out));
    }

    /** Values under every key of {@code allOf} (all values when it is empty) and under no key of {@code noneOf}. */
    public List<V> difference(Collection<? extends K> allOf, Collection<? extends K> noneOf) {
        Objects.requireNonNull(allOf, "allOf");
        Objects.requireNonNull(noneOf, "noneOf");
        return collect(out -> index.forEachMatching(allOf, noneOf, out));
    }

    /** Passes the values of {@link #difference} to {@code consumer} without building a list. */
    public void forEachMatch(Collection<? extends K> allOf, Collection<? extends K> noneOf,
            Consumer<? super V> consumer) {
        Objects.requireNonNull(allOf, "allOf");
        Objects.requireNonNull(noneOf, "noneOf");
        Objects.requireNonNull(consumer, "consumer");
        index.forEachMatching(allOf, noneOf, consumer);
    }

    /** Every key that has a value, in no particular order; an unmodifiable view. */
    public Set<K> keys() {
        return index.keys();
    }

    /** Number of values under {@code key}, without building a list. */
    public int count(K key) {
        return index.count(key);
    }

    public int size() {
        return index.size();
    }

    public int keyCount() {
        return index.keyCount();
    }

    private static <V> List<V> collect(Consumer<Consumer<V>> query) {
        List<V> matches = new ArrayList<>();
        query.accept(matches::add);
        return Collections.unmodifiableList(matches);
    }
}
