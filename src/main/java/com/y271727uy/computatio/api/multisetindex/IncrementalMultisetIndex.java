package com.y271727uy.computatio.api.multisetindex;

import com.y271727uy.computatio.algorithm.incrementalindex.LayeredIndex;
import com.y271727uy.computatio.algorithm.incrementalindex.LayeredIndex.Entry;
import com.y271727uy.computatio.algorithm.multisetindex.AbstractMultisetIndex;
import com.y271727uy.computatio.algorithm.multisetindex.CountingMultisetIndex;
import com.y271727uy.computatio.api.diff.ChangeSet;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * A {@link MultisetIndex} over values with stable ids that accepts change sets.
 *
 * <p>Immutable: {@link #apply} returns a new version that shares the large base index, so an older version is a
 * snapshot and may be read from other threads. An update rebuilds only the delta, in time proportional to
 * {@link #deltaSize} plus {@link #hiddenSize}; call {@link #compact} when these grow large against
 * {@link #baseSize}. The library never compacts on its own.</p>
 *
 * <p>As in {@link MultisetIndex}, a predicate may run on several threads when an index holds 1000 or more values
 * without features.</p>
 *
 * @param <I> stable id
 * @param <V> value
 */
public final class IncrementalMultisetIndex<I, V> {
    private final LayeredIndex<I, V, CountingMultisetIndex<Entry<I, V>>> layers;

    private IncrementalMultisetIndex(LayeredIndex<I, V, CountingMultisetIndex<Entry<I, V>>> layers) {
        this.layers = layers;
    }

    /** {@code features} is called again for values that are added, modified or compacted. */
    public static <I, V> IncrementalMultisetIndex<I, V> build(Map<I, V> values,
            Function<? super V, FeatureMultiset> features) {
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(features, "features");
        return new IncrementalMultisetIndex<>(LayeredIndex.build(values, entries -> index(entries, features)));
    }

    private static <I, V> CountingMultisetIndex<Entry<I, V>> index(Collection<Entry<I, V>> entries,
            Function<? super V, FeatureMultiset> features) {
        return AbstractMultisetIndex.build(new CountingMultisetIndex<Entry<I, V>>(
                entry -> FeatureMultiset.require(features.apply(entry.value()), "features result").internal(),
                entry -> true, (entry, table) -> { }, null), entries);
    }

    /**
     * The index after {@code changes}. Throws {@link IllegalArgumentException} when an added id is already present or
     * a removed or modified id is missing; this version stays as it was.
     */
    public IncrementalMultisetIndex<I, V> apply(ChangeSet<I, V> changes) {
        Objects.requireNonNull(changes, "changes");
        return new IncrementalMultisetIndex<>(layers.apply(changes.added(), changes.removed().keySet(), changes.modified()));
    }

    /** The same content rebuilt into one base index. */
    public IncrementalMultisetIndex<I, V> compact() {
        return new IncrementalMultisetIndex<>(layers.compact());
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

    /** One match, or {@code null}. */
    public V findAny(FeatureMultiset available, Predicate<? super V> predicate) {
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(predicate, "predicate");
        int[] keys = available.keys();
        List<V> found = new ArrayList<>(1);
        layers.query((index, visible) -> {
            if (!found.isEmpty()) return;
            Entry<I, V> match = index.findAnyMatch(available.internal(), keys,
                    entry -> visible.test(entry) && predicate.test(entry.value()));
            if (match != null) found.add(match.value());
        });
        return found.isEmpty() ? null : found.get(0);
    }

    /** All matches in an unmodifiable list, in no particular order. */
    public List<V> findAll(FeatureMultiset available, Predicate<? super V> predicate) {
        List<V> matches = new ArrayList<>();
        forEachMatch(available, predicate, (id, value) -> matches.add(value));
        return Collections.unmodifiableList(matches);
    }

    /**
     * Passes the id and value of every match to {@code consumer} on the calling thread. Neither callback may modify {@code available}.
     */
    public void forEachMatch(FeatureMultiset available, Predicate<? super V> predicate,
            BiConsumer<? super I, ? super V> consumer) {
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(predicate, "predicate");
        Objects.requireNonNull(consumer, "consumer");
        int[] keys = available.keys();
        layers.query((index, visible) -> index.forEachMatch(available.internal(), keys,
                entry -> visible.test(entry) && predicate.test(entry.value()),
                entry -> consumer.accept(entry.id(), entry.value())));
    }
}
