package com.y271727uy.computatio.algorithm.diff;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * Net change between two keyed states, stored as the old value ({@code before}) and the new value ({@code after}) of
 * every touched key. A key only in {@code after} was added, only in {@code before} removed, in both modified.
 */
public final class KeyedChanges<K, V> {
    /** Receives each key once: keys of the current state in its order, then removed keys in the previous order. */
    public interface Visitor<K, V> {
        void added(K key, V value);

        void removed(K key, V value);

        void modified(K key, V before, V after);

        void unchanged(K key, V before, V after);
    }

    private final Map<K, V> added = new LinkedHashMap<>();
    private final Map<K, V> removed = new LinkedHashMap<>();
    private final Map<K, V> replaced = new LinkedHashMap<>();
    private final Map<K, V> modified = new LinkedHashMap<>();

    private KeyedChanges() {
    }

    public static <K, V> void visit(Map<K, V> previous, Map<K, V> current,
            BiPredicate<? super V, ? super V> equality, Visitor<? super K, ? super V> visitor) {
        current.forEach((key, after) -> {
            Objects.requireNonNull(after, "current value");
            V before = previous.get(key);
            if (before == null) {
                if (previous.containsKey(key)) throw new NullPointerException("previous value");
                visitor.added(key, after);
            } else if (equality.test(before, after)) {
                visitor.unchanged(key, before, after);
            } else {
                visitor.modified(key, before, after);
            }
        });
        previous.forEach((key, before) -> {
            if (!current.containsKey(key)) visitor.removed(key, Objects.requireNonNull(before, "previous value"));
        });
    }

    public static <K, V> KeyedChanges<K, V> compare(Map<K, V> previous, Map<K, V> current,
            BiPredicate<? super V, ? super V> equality) {
        KeyedChanges<K, V> changes = new KeyedChanges<>();
        visit(previous, current, equality, new Visitor<K, V>() {
            @Override public void added(K key, V value) { changes.record(key, null, value); }
            @Override public void removed(K key, V value) { changes.record(key, value, null); }
            @Override public void modified(K key, V before, V after) { changes.record(key, before, after); }
            @Override public void unchanged(K key, V before, V after) { }
        });
        return changes;
    }

    /** Keys {@code values} by a stable id; two values with one id are rejected. */
    public static <K, V> Map<K, V> byId(Collection<? extends V> values, Function<? super V, ? extends K> id) {
        Map<K, V> keyed = new LinkedHashMap<>();
        for (V value : values) {
            Objects.requireNonNull(value, "value");
            K key = id.apply(value);
            if (keyed.putIfAbsent(key, value) != null) throw new IllegalArgumentException("Duplicate id: " + key);
        }
        return keyed;
    }

    /** The net effect of this change followed by {@code next}; {@code next} must start where this one ends. */
    public KeyedChanges<K, V> then(KeyedChanges<K, V> next, BiPredicate<? super V, ? super V> equality) {
        KeyedChanges<K, V> result = new KeyedChanges<>();
        forEach((key, before, after) -> {
            if (!next.touches(key)) {
                result.record(key, before, after);
                return;
            }
            if ((after == null) != (next.before(key) == null)) {
                throw new IllegalArgumentException("Changes do not follow each other at key: " + key);
            }
            V last = next.after(key);
            if (before == null && last == null) return;
            if (before != null && last != null && equality.test(before, last)) return;
            result.record(key, before, last);
        });
        next.forEach((key, before, after) -> {
            if (!touches(key)) result.record(key, before, after);
        });
        return result;
    }

    /** The change that leads back. */
    public KeyedChanges<K, V> inverse() {
        KeyedChanges<K, V> result = new KeyedChanges<>();
        forEach((key, before, after) -> result.record(key, after, before));
        return result;
    }

    /** All touched keys: added, modified, removed. */
    public Set<K> keys() {
        Set<K> keys = new LinkedHashSet<>(added.keySet());
        keys.addAll(modified.keySet());
        keys.addAll(removed.keySet());
        return keys;
    }

    /** A changed copy of {@code state}: surviving keys keep their position and added keys come last. */
    public Map<K, V> applyTo(Map<K, V> state) {
        Map<K, V> result = new LinkedHashMap<>(state);
        forEach((key, before, after) -> {
            if ((before != null) != result.containsKey(key)) {
                throw new IllegalArgumentException("Change does not fit the state at key: " + key);
            }
            if (after == null) result.remove(key);
            else result.put(key, after);
        });
        return result;
    }

    public Map<K, V> added() { return Collections.unmodifiableMap(added); }

    public Map<K, V> removed() { return Collections.unmodifiableMap(removed); }

    /** Old values of the modified keys. */
    public Map<K, V> replaced() { return Collections.unmodifiableMap(replaced); }

    /** New values of the modified keys. */
    public Map<K, V> modified() { return Collections.unmodifiableMap(modified); }

    public int size() { return added.size() + removed.size() + modified.size(); }

    private interface Step<K, V> {
        void accept(K key, V before, V after);
    }

    private void forEach(Step<K, V> step) {
        added.forEach((key, after) -> step.accept(key, null, after));
        modified.forEach((key, after) -> step.accept(key, replaced.get(key), after));
        removed.forEach((key, before) -> step.accept(key, before, null));
    }

    private void record(K key, V before, V after) {
        if (before == null) {
            added.put(key, after);
        } else if (after == null) {
            removed.put(key, before);
        } else {
            replaced.put(key, before);
            modified.put(key, after);
        }
    }

    private boolean touches(K key) {
        return added.containsKey(key) || removed.containsKey(key) || modified.containsKey(key);
    }

    private V before(K key) {
        V value = removed.get(key);
        return value != null ? value : replaced.get(key);
    }

    private V after(K key) {
        V value = added.get(key);
        return value != null ? value : modified.get(key);
    }
}
