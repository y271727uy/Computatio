package com.y271727uy.computatio.api.invertedindex;

import com.y271727uy.computatio.algorithm.incrementalindex.LayeredIndex;
import com.y271727uy.computatio.algorithm.incrementalindex.LayeredIndex.Entry;
import com.y271727uy.computatio.algorithm.invertedindex.PostingIndex;
import com.y271727uy.computatio.api.diff.ChangeSet;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * An {@link InvertedIndex} over values with stable ids that accepts change sets.
 *
 * <p>Immutable: {@link #apply} returns a new version that shares the large base index, so an older version is a
 * snapshot and may be read from other threads. An update rebuilds only the delta, in time proportional to
 * {@link #deltaSize} plus {@link #hiddenSize}; call {@link #compact} when these grow large against
 * {@link #baseSize}. The library never compacts on its own.</p>
 *
 * <p>Queries return unmodifiable lists: base values first, then added and modified ones.</p>
 *
 * @param <I> stable id
 * @param <K> key a value is found under
 * @param <V> value
 */
public final class IncrementalInvertedIndex<I, K, V> {
    private final LayeredIndex<I, V, PostingIndex<K, Entry<I, V>>> layers;

    private IncrementalInvertedIndex(LayeredIndex<I, V, PostingIndex<K, Entry<I, V>>> layers) {
        this.layers = layers;
    }

    /** {@code keys} gives the keys of one value; it is called again for values that are added, modified or compacted. */
    public static <I, K, V> IncrementalInvertedIndex<I, K, V> build(Map<I, V> values,
            Function<? super V, ? extends Iterable<? extends K>> keys) {
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(keys, "keys");
        return new IncrementalInvertedIndex<>(LayeredIndex.build(values,
                entries -> PostingIndex.build(entries, entry -> keys.apply(entry.value()))));
    }

    /**
     * The index after {@code changes}. Throws {@link IllegalArgumentException} when an added id is already present or
     * a removed or modified id is missing; this version stays as it was.
     */
    public IncrementalInvertedIndex<I, K, V> apply(ChangeSet<I, V> changes) {
        Objects.requireNonNull(changes, "changes");
        return new IncrementalInvertedIndex<>(layers.apply(changes.added(), changes.removed().keySet(), changes.modified()));
    }

    /** The same content rebuilt into one base index. */
    public IncrementalInvertedIndex<I, K, V> compact() {
        return new IncrementalInvertedIndex<>(layers.compact());
    }

    /** The value of {@code id}, or {@code null}. */
    public V get(I id) {
        return layers.get(id);
    }

    public boolean contains(I id) {
        return layers.get(id) != null;
    }

    /** Passes every id and value to {@code consumer}. */
    public void forEach(BiConsumer<? super I, ? super V> consumer) {
        Objects.requireNonNull(consumer, "consumer");
        layers.forEach(consumer);
    }

    public int size() {
        return layers.size();
    }

    /** Entries of the base index, including hidden ones. */
    public int baseSize() {
        return layers.baseSize();
    }

    /** Entries added or modified since the base was built. */
    public int deltaSize() {
        return layers.deltaSize();
    }

    /** Base entries that were removed or replaced and are skipped by queries. */
    public int hiddenSize() {
        return layers.hiddenSize();
    }

    /** Values under {@code key}. */
    public List<V> lookup(K key) {
        return collect((index, out) -> index.forEachUnder(key, out));
    }

    /** Values under every key; all values when {@code keys} is empty. */
    public List<V> intersect(Collection<? extends K> keys) {
        return difference(keys, List.of());
    }

    /** Values under at least one key. */
    public List<V> union(Collection<? extends K> keys) {
        Objects.requireNonNull(keys, "keys");
        return collect((index, out) -> index.forEachUnderAny(keys, out));
    }

    /** Values under every key of {@code allOf} (all values when it is empty) and under no key of {@code noneOf}. */
    public List<V> difference(Collection<? extends K> allOf, Collection<? extends K> noneOf) {
        Objects.requireNonNull(allOf, "allOf");
        Objects.requireNonNull(noneOf, "noneOf");
        return collect((index, out) -> index.forEachMatching(allOf, noneOf, out));
    }

    /** Passes the ids and values of {@link #difference} to {@code consumer} without building a list. */
    public void forEachMatch(Collection<? extends K> allOf, Collection<? extends K> noneOf,
            BiConsumer<? super I, ? super V> consumer) {
        Objects.requireNonNull(allOf, "allOf");
        Objects.requireNonNull(noneOf, "noneOf");
        Objects.requireNonNull(consumer, "consumer");
        layers.query((index, visible) -> index.forEachMatching(allOf, noneOf, entry -> {
            if (visible.test(entry)) consumer.accept(entry.id(), entry.value());
        }));
    }

    private List<V> collect(BiConsumer<PostingIndex<K, Entry<I, V>>, Consumer<Entry<I, V>>> query) {
        List<V> matches = new ArrayList<>();
        layers.query((index, visible) -> query.accept(index, entry -> {
            if (visible.test(entry)) matches.add(entry.value());
        }));
        return Collections.unmodifiableList(matches);
    }
}
