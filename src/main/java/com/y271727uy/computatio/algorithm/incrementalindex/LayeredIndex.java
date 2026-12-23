package com.y271727uy.computatio.algorithm.incrementalindex;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Adds updates to an index type {@code X} that can only be built whole. A large base index is shared between
 * versions; removed and replaced base entries are hidden, and new values live in a small delta index that is rebuilt
 * on every update. An update costs time in the delta and the hidden entries, not in the base.
 *
 * <p>Instances are immutable, so an older version stays a valid snapshot.</p>
 */
public final class LayeredIndex<I, V, X> {
    public record Entry<I, V>(I id, V value) { }

    private final Function<Collection<Entry<I, V>>, X> builder;
    private final Map<I, Entry<I, V>> base;
    private final X baseIndex;
    private final Set<I> hidden;
    private final Map<I, Entry<I, V>> delta;
    private final X deltaIndex;

    private LayeredIndex(Function<Collection<Entry<I, V>>, X> builder, Map<I, Entry<I, V>> base, X baseIndex,
            Set<I> hidden, Map<I, Entry<I, V>> delta) {
        this.builder = builder;
        this.base = base;
        this.baseIndex = baseIndex;
        this.hidden = hidden;
        this.delta = delta;
        this.deltaIndex = builder.apply(delta.values());
    }

    public static <I, V, X> LayeredIndex<I, V, X> build(Map<I, V> values,
            Function<Collection<Entry<I, V>>, X> builder) {
        Map<I, Entry<I, V>> base = new LinkedHashMap<>();
        values.forEach((id, value) -> base.put(id, entry(id, value)));
        return ofBase(builder, base);
    }

    private static <I, V, X> LayeredIndex<I, V, X> ofBase(Function<Collection<Entry<I, V>>, X> builder,
            Map<I, Entry<I, V>> base) {
        return new LayeredIndex<>(builder, base, builder.apply(base.values()), Set.of(), Map.of());
    }

    /** Rejects a change that does not fit the current ids; this version is untouched either way. */
    public LayeredIndex<I, V, X> apply(Map<I, V> added, Collection<I> removed, Map<I, V> modified) {
        if (added.isEmpty() && removed.isEmpty() && modified.isEmpty()) return this;
        Set<I> nextHidden = new HashSet<>(hidden);
        Map<I, Entry<I, V>> nextDelta = new LinkedHashMap<>(delta);
        for (I id : removed) {
            requirePresent(id);
            nextDelta.remove(id);
            if (base.containsKey(id)) nextHidden.add(id);
        }
        modified.forEach((id, value) -> {
            requirePresent(id);
            nextDelta.put(id, entry(id, value));
            if (base.containsKey(id)) nextHidden.add(id);
        });
        added.forEach((id, value) -> {
            if (get(id) != null) throw new IllegalArgumentException("Added id is already indexed: " + id);
            nextDelta.put(id, entry(id, value));
        });
        return new LayeredIndex<>(builder, base, baseIndex, nextHidden, nextDelta);
    }

    /** The same content in a fresh base with an empty delta. */
    public LayeredIndex<I, V, X> compact() {
        if (hidden.isEmpty() && delta.isEmpty()) return this;
        Map<I, Entry<I, V>> merged = new LinkedHashMap<>();
        base.forEach((id, entry) -> {
            if (!hidden.contains(id)) merged.put(id, entry);
        });
        merged.putAll(delta);
        return ofBase(builder, merged);
    }

    /** Runs {@code query} on the base and then on the delta, each with a test that rejects hidden entries. */
    public void query(BiConsumer<X, Predicate<Entry<I, V>>> query) {
        query.accept(baseIndex, entry -> !hidden.contains(entry.id()));
        query.accept(deltaIndex, entry -> true);
    }

    /** Every visible entry, base first. */
    public void forEach(BiConsumer<? super I, ? super V> consumer) {
        base.forEach((id, entry) -> {
            if (!hidden.contains(id)) consumer.accept(id, entry.value());
        });
        delta.forEach((id, entry) -> consumer.accept(id, entry.value()));
    }

    /** The value of {@code id}, or {@code null}. */
    public V get(I id) {
        Entry<I, V> entry = delta.get(id);
        if (entry == null && !hidden.contains(id)) entry = base.get(id);
        return entry == null ? null : entry.value();
    }

    public int size() { return base.size() - hidden.size() + delta.size(); }

    public int baseSize() { return base.size(); }

    public int deltaSize() { return delta.size(); }

    public int hiddenSize() { return hidden.size(); }

    private void requirePresent(I id) {
        if (get(id) == null) throw new IllegalArgumentException("Changed id is not indexed: " + id);
    }

    private static <I, V> Entry<I, V> entry(I id, V value) {
        return new Entry<>(id, Objects.requireNonNull(value, "value"));
    }
}
