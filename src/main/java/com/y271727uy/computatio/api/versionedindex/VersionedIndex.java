package com.y271727uy.computatio.api.versionedindex;

import com.y271727uy.computatio.algorithm.versionedindex.VersionedMap;
import com.y271727uy.computatio.api.diff.ChangeSet;
import com.y271727uy.computatio.api.diff.Diff;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * Immutable map that records in which version each key last changed. A result computed from a key stays valid while
 * {@link #versionOf} gives the same number.
 *
 * <p>An update returns a new index, so an older one is a snapshot, may be read from other threads, and is simply kept
 * when an update has to be abandoned. An update copies the map, in time proportional to its size.</p>
 *
 * <p>Version numbers are positive, increase, and are never used twice while the program runs: not by an abandoned
 * update, not by a key that is removed and added again, and not by another index. They are not consecutive and mean
 * nothing after a restart, so do not store them.</p>
 */
public final class VersionedIndex<K, V> {
    /**
     * Keys changed since some version: {@code updated} keys exist now, {@code removed} keys do not. A removed key may
     * have been added after that version too. Both sets are unmodifiable.
     */
    public record ChangedKeys<K>(Set<K> updated, Set<K> removed) {
        public ChangedKeys {
            updated = Collections.unmodifiableSet(updated);
            removed = Collections.unmodifiableSet(removed);
        }

        public boolean isEmpty() {
            return updated.isEmpty() && removed.isEmpty();
        }
    }

    private final VersionedMap<K, V> map;

    private VersionedIndex(VersionedMap<K, V> map) {
        this.map = map;
    }

    /** Copies {@code values}; all keys start with the same new version. */
    public static <K, V> VersionedIndex<K, V> build(Map<K, V> values) {
        return new VersionedIndex<>(VersionedMap.of(Objects.requireNonNull(values, "values")));
    }

    /**
     * The index after {@code changes}, which together form one version; the same index when there are none. Throws
     * {@link IllegalArgumentException} when an added key is already present or another changed key is missing.
     */
    public VersionedIndex<K, V> apply(ChangeSet<K, V> changes) {
        Objects.requireNonNull(changes, "changes");
        if (changes.isEmpty()) return this;
        return new VersionedIndex<>(map.apply(
                changes.applyTo(map.values()), changes.added().keySet(), changes.modified().keySet(),
                changes.removed().keySet()));
    }

    /** Moves to the content of {@code current}. Keys whose values {@code equality} accepts keep value and version. */
    public VersionedIndex<K, V> update(Map<K, V> current, BiPredicate<? super V, ? super V> equality) {
        return apply(Diff.compare(map.values(), current, equality));
    }

    /** The value of {@code key}, or {@code null}. */
    public V get(K key) {
        return map.values().get(key);
    }

    /** The version in which {@code key} was added or last modified, or 0 when it is missing. */
    public long versionOf(K key) {
        return map.versionOf(key);
    }

    /** The version of the last change to any key. */
    public long version() {
        return map.version();
    }

    /** The earliest version {@link #changedSince} still accepts. */
    public long oldestVersion() {
        return map.oldestVersion();
    }

    /**
     * What changed after {@code version}, which must be a {@link #version} this index went through. A version of
     * another branch or index, or one that was forgotten, throws {@link IllegalArgumentException}, because the answer
     * would be incomplete; recompute everything then.
     */
    public ChangedKeys<K> changedSince(long version) {
        return new ChangedKeys<>(map.updatedSince(version), map.removedSince(version));
    }

    /**
     * The same content without the history before {@code version}, which frees the records of keys removed until then.
     * Without this call those records are kept forever.
     */
    public VersionedIndex<K, V> forgetBefore(long version) {
        return new VersionedIndex<>(map.forgetBefore(version));
    }

    /** All keys and values, unmodifiable. */
    public Map<K, V> asMap() {
        return map.values();
    }

    public int size() {
        return map.values().size();
    }
}
