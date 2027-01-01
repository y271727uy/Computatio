package com.y271727uy.computatio.api.boundedresource;

/**
 * A cache with a fixed entry limit. Adding a new key to a full cache evicts the least recently used entry.
 *
 * <p>A successful {@link #get}, a {@link #put} or a {@link #putIfAbsent} makes the key the most recently used.
 * Use {@link #containsKey} to check membership without affecting eviction. Null keys and values are allowed.</p>
 *
 * <p>Instances are not thread-safe. Confine each cache to one thread or synchronize all access, including reads.</p>
 *
 * <p>中文：容量按条目数计算。缓存已满时，插入新键会淘汰最久未访问的条目。读取命中、写入以及调用
 * {@code putIfAbsent} 都会刷新访问顺序。只想检查键是否存在时用 {@code containsKey}。
 * 键和值均可为 {@code null}。多线程共享时，读写都需要外部同步。</p>
 *
 * <pre>{@code
 * var cache = new BoundedLruCache<String, Integer>(2);
 * cache.put("a", 1);
 * cache.put("b", 2);
 * cache.get("a");          // a is now the most recently used key
 * cache.containsKey("b");  // b is still the least recently used key
 * cache.put("c", 3);       // evicts b
 * }</pre>
 *
 * @param <K> key type
 * @param <V> cached value type
 */
public final class BoundedLruCache<K, V> {
    private final com.y271727uy.computatio.algorithm.boundedresource.BoundedLruCache<K, V> delegate;

    /**
     * Creates an empty cache.
     *
     * @param capacity maximum number of entries
     * @throws IllegalArgumentException if capacity is zero or negative
     */
    public BoundedLruCache(int capacity) {
        delegate = new com.y271727uy.computatio.algorithm.boundedresource.BoundedLruCache<>(capacity);
    }

    /**
     * Marks a hit as most recently used. A miss leaves access order unchanged.
     *
     * @param key key to look up
     * @return the cached value, or {@code null} for a miss or a stored null.
     *         Use {@link #containsKey} to distinguish these cases.
     */
    public V get(K key) { return delegate.get(key); }

    /**
     * Inserts or replaces a mapping and marks it as most recently used.
     * Replacing a value never evicts another key.
     *
     * @param key key to associate with the value
     * @param value value to cache
     */
    public void put(K key, V value) { delegate.put(key, value); }

    /**
     * Stores the value if the key is absent or mapped to {@code null}.
     * The key becomes most recently used even when the existing value is retained.
     *
     * @param key key to look up
     * @param value value to store if there is no non-null mapping
     * @return the previous value, or {@code null} if the supplied value was stored
     */
    public V putIfAbsent(K key, V value) { return delegate.putIfAbsent(key, value); }

    /**
     * Checks membership without changing access order.
     *
     * @param key key to check
     * @return {@code true} if the key is present, even when its value is {@code null}
     */
    public boolean containsKey(K key) { return delegate.containsKey(key); }

    /** @return the current number of entries, including those with null values */
    public int size() { return delegate.size(); }

    /** Removes all entries and keeps the configured capacity for reuse. */
    public void clear() { delegate.clear(); }
}
