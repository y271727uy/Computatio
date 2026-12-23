package com.y271727uy.computatio.api.diff;

import com.y271727uy.computatio.algorithm.diff.KeyedChanges;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * Immutable net change between two keyed states; see {@link Diff}. Unchanged keys are not stored, use
 * {@link Diff#visit} to see them. All maps are unmodifiable.
 */
public final class ChangeSet<K, V> {
    private final KeyedChanges<K, V> changes;

    ChangeSet(KeyedChanges<K, V> changes) {
        this.changes = changes;
    }

    /** Keys that only the current state has, with their values. */
    public Map<K, V> added() {
        return changes.added();
    }

    /** Keys that only the previous state has, with their last values. */
    public Map<K, V> removed() {
        return changes.removed();
    }

    /** Keys whose value changed, with the new values. */
    public Map<K, V> modified() {
        return changes.modified();
    }

    /** The same keys as {@link #modified}, with the old values. */
    public Map<K, V> replaced() {
        return changes.replaced();
    }

    /** Every added, modified and removed key, in a new set; for example the start of an invalidation. */
    public Set<K> keys() {
        return changes.keys();
    }

    /** The change that leads from the current state back to the previous one. */
    public ChangeSet<K, V> inverse() {
        return new ChangeSet<>(changes.inverse());
    }

    /**
     * A changed copy of {@code state}; surviving keys keep their position and added keys come last. Throws
     * {@link IllegalArgumentException} when an added key is already present or another touched key is missing.
     */
    public Map<K, V> applyTo(Map<K, V> state) {
        Objects.requireNonNull(state, "state");
        return changes.applyTo(state);
    }

    /** Number of added, removed and modified keys. */
    public int size() {
        return changes.size();
    }

    public boolean isEmpty() {
        return size() == 0;
    }

    /**
     * The net effect of this change followed by {@code next}. A key that ends where it started, by {@code equality},
     * drops out. {@code next} must start from the state this change leads to; a key whose presence contradicts that
     * throws {@link IllegalArgumentException}.
     */
    public ChangeSet<K, V> then(ChangeSet<K, V> next, BiPredicate<? super V, ? super V> equality) {
        Objects.requireNonNull(next, "next");
        Objects.requireNonNull(equality, "equality");
        return new ChangeSet<>(changes.then(next.changes, equality));
    }
}
