package com.y271727uy.computatio.algorithm.versionedindex;

import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Immutable map that knows in which version each key last changed. Versions come from one counter for the whole
 * process, so two branches of one map, or two maps, never use the same number for different content.
 */
public final class VersionedMap<K, V> {
    private static final AtomicLong LAST_VERSION = new AtomicLong();

    private final Map<K, V> values;
    private final Object2LongOpenHashMap<K> versions;
    /** The version that removed each missing key, as far back as the history reaches. */
    private final Object2LongOpenHashMap<K> removals;
    /** Ascending versions this map went through; the last one is current. */
    private final long[] history;

    private VersionedMap(Map<K, V> values, Object2LongOpenHashMap<K> versions, Object2LongOpenHashMap<K> removals,
            long[] history) {
        this.values = values;
        this.versions = versions;
        this.removals = removals;
        this.history = history;
    }

    public static <K, V> VersionedMap<K, V> of(Map<K, V> source) {
        long version = LAST_VERSION.incrementAndGet();
        Map<K, V> values = new LinkedHashMap<>(source);
        Object2LongOpenHashMap<K> versions = new Object2LongOpenHashMap<>(values.size());
        values.forEach((key, value) -> {
            Objects.requireNonNull(value, "value");
            versions.put(key, version);
        });
        return new VersionedMap<>(values, versions, new Object2LongOpenHashMap<>(), new long[] {version});
    }

    /** The next version, holding {@code nextValues}, which the caller hands over; the key sets say what differs. */
    public VersionedMap<K, V> apply(Map<K, V> nextValues, Set<K> added, Set<K> modified, Set<K> removed) {
        Object2LongOpenHashMap<K> nextVersions = versions.clone();
        Object2LongOpenHashMap<K> nextRemovals = removals.clone();
        long version = LAST_VERSION.incrementAndGet();
        for (K key : added) {
            nextVersions.put(key, version);
            nextRemovals.removeLong(key);
        }
        for (K key : modified) nextVersions.put(key, version);
        for (K key : removed) {
            nextVersions.removeLong(key);
            nextRemovals.put(key, version);
        }
        long[] nextHistory = Arrays.copyOf(history, history.length + 1);
        nextHistory[history.length] = version;
        return new VersionedMap<>(nextValues, nextVersions, nextRemovals, nextHistory);
    }

    /** Drops what is only needed to answer {@link #updatedSince} and {@link #removedSince} before {@code version}. */
    public VersionedMap<K, V> forgetBefore(long version) {
        int from = position(version);
        if (from == 0) return this;
        Object2LongOpenHashMap<K> kept = new Object2LongOpenHashMap<>();
        removals.object2LongEntrySet().fastForEach(entry -> {
            if (entry.getLongValue() > version) kept.put(entry.getKey(), entry.getLongValue());
        });
        return new VersionedMap<>(values, versions, kept, Arrays.copyOfRange(history, from, history.length));
    }

    public Map<K, V> values() { return Collections.unmodifiableMap(values); }

    public long version() { return history[history.length - 1]; }

    public long oldestVersion() { return history[0]; }

    /** 0 for a missing key. */
    public long versionOf(K key) { return versions.getLong(key); }

    public Set<K> updatedSince(long version) { return after(versions, version); }

    public Set<K> removedSince(long version) { return after(removals, version); }

    private Set<K> after(Object2LongOpenHashMap<K> changes, long version) {
        position(version);
        Set<K> keys = new LinkedHashSet<>();
        if (version == version()) return keys;
        changes.object2LongEntrySet().fastForEach(entry -> {
            if (entry.getLongValue() > version) keys.add(entry.getKey());
        });
        return keys;
    }

    private int position(long version) {
        int at = Arrays.binarySearch(history, version);
        if (at < 0) throw new IllegalArgumentException("Version " + version + " is not in the kept history");
        return at;
    }
}
