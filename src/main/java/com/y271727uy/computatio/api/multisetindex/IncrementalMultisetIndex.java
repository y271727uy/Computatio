package com.y271727uy.computatio.api.multisetindex;

import com.y271727uy.computatio.algorithm.incrementalindex.LayeredIndex;
import com.y271727uy.computatio.algorithm.incrementalindex.LayeredIndex.Entry;
import com.y271727uy.computatio.algorithm.multisetindex.CountingMultisetIndex;
import com.y271727uy.computatio.api.diff.ChangeSet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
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
 * <p>{@link #findAny} and the order of {@link #findAll} depend on which values were updated and when the index was
 * compacted. Use {@link #findFirst} when the same content must always give the same answer.</p>
 *
 * <p>By default a predicate may run on several threads when a layer holds 1000 or more values without features; see
 * {@link MultisetIndex.Options#supportsParallel}.</p>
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
        return build(values, features, MultisetIndex.Options.defaults());
    }

    /**
     * Builds with the policies of a {@link MultisetIndex}. They apply to the base and the delta separately, so a
     * fallback comparator does not order values across the two. The feature count callback runs again for every value
     * whose layer is rebuilt: all delta values on {@link #apply}, everything on {@link #compact}.
     */
    public static <I, V> IncrementalMultisetIndex<I, V> build(Map<I, V> values,
            Function<? super V, FeatureMultiset> features, MultisetIndex.Options<V> options) {
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(features, "features");
        Objects.requireNonNull(options, "options");
        return new IncrementalMultisetIndex<>(LayeredIndex.build(values,
                entries -> options.index(entries, Entry::value, features)));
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

    /**
     * The least match by {@code order}, or {@code null}. The answer depends only on the indexed content, not on past
     * updates or compaction, provided {@code order} never calls two different values equal. All candidates are
     * visited, but {@code predicate} is skipped for a candidate that does not precede the best match so far.
     * {@code order} may run on the same threads as {@code predicate}.
     */
    public V findFirst(FeatureMultiset available, Predicate<? super V> predicate, Comparator<? super V> order) {
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(predicate, "predicate");
        Objects.requireNonNull(order, "order");
        int[] keys = available.keys();
        Comparator<Entry<I, V>> entryOrder = (a, b) -> order.compare(a.value(), b.value());
        List<Entry<I, V>> best = new ArrayList<>(1);
        layers.query((index, visible) -> {
            Entry<I, V> bound = best.isEmpty() ? null : best.get(0);
            Entry<I, V> match = index.findFirstMatch(available.internal(), keys,
                    entry -> visible.test(entry) && predicate.test(entry.value()), entryOrder, bound);
            best.clear();
            if (match != null) best.add(match);
        });
        return best.isEmpty() ? null : best.get(0).value();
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
