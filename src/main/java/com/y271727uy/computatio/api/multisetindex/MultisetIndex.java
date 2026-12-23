package com.y271727uy.computatio.api.multisetindex;

import com.y271727uy.computatio.algorithm.multisetindex.AbstractMultisetIndex;
import com.y271727uy.computatio.algorithm.multisetindex.CountingMultisetIndex;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

public final class MultisetIndex<R> {
    private final CountingMultisetIndex<R> database;

    private MultisetIndex(CountingMultisetIndex<R> database) {
        this.database = database;
    }

    public static <R> MultisetIndex<R> build(
            Collection<R> values, Function<R, FeatureMultiset> featureExtractor) {
        return build(values, featureExtractor, Options.defaults());
    }

    public static <R> MultisetIndex<R> build(
            Collection<R> values,
            Function<R, FeatureMultiset> featureExtractor,
            Options<R> options) {
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(featureExtractor, "featureExtractor");
        Objects.requireNonNull(options, "options");
        return new MultisetIndex<>(options.index(values, Function.identity(), featureExtractor));
    }

    public R findAny(FeatureMultiset available, Predicate<R> predicate) {
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(predicate, "predicate");
        return database.findAnyMatch(available.internal(), available.keys(), predicate);
    }

    /**
     * The least match by {@code order}, or {@code null}. Unlike {@link #findAny} the answer does not depend on how the
     * index is laid out, provided {@code order} never calls two different values equal. All candidates are visited,
     * but {@code predicate} is skipped for a candidate that does not precede the best match so far. {@code order} may
     * run on the same threads as {@code predicate}.
     */
    public R findFirst(FeatureMultiset available, Predicate<? super R> predicate, Comparator<? super R> order) {
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(predicate, "predicate");
        Objects.requireNonNull(order, "order");
        return database.findFirstMatch(available.internal(), available.keys(), predicate, order, null);
    }

    /** All matches in an unmodifiable list, in no particular order. */
    public List<R> findAll(FeatureMultiset available, Predicate<R> predicate) {
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(predicate, "predicate");
        return Collections.unmodifiableList(
                database.collectMatches(available.internal(), available.keys(), predicate));
    }

    /**
     * Like {@link #findAll}, but in the order the values were passed to {@code build}, at the cost of sorting the
     * matches. An instance that was passed more than once is grouped at its first position.
     */
    public List<R> findAllInOrder(FeatureMultiset available, Predicate<R> predicate) {
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(predicate, "predicate");
        return Collections.unmodifiableList(
                database.collectMatchesInOrder(available.internal(), available.keys(), predicate));
    }

    /**
     * Passes every match to {@code consumer} on the calling thread without building a result list, in the same order
     * as {@link #findAll}. Neither callback may modify {@code available}.
     */
    public void forEachMatch(FeatureMultiset available, Predicate<R> predicate, Consumer<? super R> consumer) {
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(predicate, "predicate");
        Objects.requireNonNull(consumer, "consumer");
        database.forEachMatch(available.internal(), available.keys(), predicate, consumer);
    }

    public int size() {
        return database.valueCount();
    }
    public int indexedSize() {
        return database.indexedValueCount();
    }

    public int fallbackSize() {
        return database.fallbackValueCount();
    }

    /**
     * Build policies, also accepted by {@link IncrementalMultisetIndex}. By default every value without features may
     * be tested on other threads once there are 1000 of them; pass {@code supportsParallel(value -> false)} when the
     * query predicate is not thread-safe.
     */
    public static final class Options<R> {
        private final Predicate<R> supportsParallel;
        private final BiConsumer<R, FeatureCounts> tableConsumer;
        private final Comparator<? super R> fallbackComparator;

        private Options(Predicate<R> supportsParallel, BiConsumer<R, FeatureCounts> tableConsumer,
                        Comparator<? super R> fallbackComparator) {
            this.supportsParallel = Objects.requireNonNull(supportsParallel, "supportsParallel");
            this.tableConsumer = Objects.requireNonNull(tableConsumer, "tableConsumer");
            this.fallbackComparator = fallbackComparator;
        }

        /** Indexes entries that each carry one value, with these policies applied to the value. */
        <E> CountingMultisetIndex<E> index(Collection<E> entries, Function<? super E, ? extends R> value,
                Function<? super R, FeatureMultiset> features) {
            return AbstractMultisetIndex.build(new CountingMultisetIndex<E>(
                    entry -> FeatureMultiset.require(features.apply(value.apply(entry)), "feature extractor result")
                            .internal(),
                    entry -> supportsParallel.test(value.apply(entry)),
                    (entry, table) -> tableConsumer.accept(value.apply(entry),
                            available -> table.match(available.internal())),
                    fallbackComparator == null ? null
                            : (a, b) -> fallbackComparator.compare(value.apply(a), value.apply(b))), entries);
        }

        public static <R> Options<R> defaults() {
            return new Options<>(value -> true, (value, table) -> { }, null);
        }

        public Options<R> supportsParallel(Predicate<R> policy) {
            return new Options<>(policy, tableConsumer, fallbackComparator);
        }

        public Options<R> onFeatureCountTable(BiConsumer<R, FeatureCounts> consumer) {
            return new Options<>(supportsParallel, consumer, fallbackComparator);
        }

        public Options<R> fallbackComparator(Comparator<? super R> comparator) {
            return new Options<>(supportsParallel, tableConsumer,
                    Objects.requireNonNull(comparator, "comparator"));
        }
    }
}
