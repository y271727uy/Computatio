package com.y271727uy.computatio.api.diff;

import com.y271727uy.computatio.algorithm.diff.KeyedChanges;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * Compares two keyed states in linear time. {@code equality} receives the previous value first and is asked even when
 * both are the same instance. Null values are rejected.
 */
public final class Diff {
    private Diff() {
    }

    /** Callbacks of {@link #visit}; each defaults to doing nothing. */
    public interface Visitor<K, V> {
        default void added(K key, V value) {
        }

        default void removed(K key, V value) {
        }

        default void modified(K key, V before, V after) {
        }

        default void unchanged(K key, V before, V after) {
        }
    }

    /** Compares with {@link Object#equals}. */
    public static <K, V> ChangeSet<K, V> compare(Map<K, V> previous, Map<K, V> current) {
        return compare(previous, current, Object::equals);
    }

    public static <K, V> ChangeSet<K, V> compare(Map<K, V> previous, Map<K, V> current,
            BiPredicate<? super V, ? super V> equality) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(equality, "equality");
        return new ChangeSet<>(KeyedChanges.compare(previous, current, equality));
    }

    /** Matches values by a stable id. Two values of one collection with the same id are rejected. */
    public static <K, V> ChangeSet<K, V> compare(Collection<? extends V> previous, Collection<? extends V> current,
            Function<? super V, ? extends K> id, BiPredicate<? super V, ? super V> equality) {
        Objects.requireNonNull(id, "id");
        return compare(KeyedChanges.<K, V>byId(previous, id), KeyedChanges.<K, V>byId(current, id), equality);
    }

    /**
     * Reports every key once without storing anything: keys of {@code current} in its order, then the removed keys in
     * the order of {@code previous}.
     */
    public static <K, V> void visit(Map<K, V> previous, Map<K, V> current,
            BiPredicate<? super V, ? super V> equality, Visitor<? super K, ? super V> visitor) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(equality, "equality");
        Objects.requireNonNull(visitor, "visitor");
        KeyedChanges.visit(previous, current, equality, new KeyedChanges.Visitor<K, V>() {
            @Override public void added(K key, V value) { visitor.added(key, value); }
            @Override public void removed(K key, V value) { visitor.removed(key, value); }
            @Override public void modified(K key, V before, V after) { visitor.modified(key, before, after); }
            @Override public void unchanged(K key, V before, V after) { visitor.unchanged(key, before, after); }
        });
    }
}
