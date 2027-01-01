package com.y271727uy.computatio.api.boundedresource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BoundedLruCacheTest {
    @Test
    void rejectsNonPositiveCapacity() {
        assertThrows(IllegalArgumentException.class, () -> new BoundedLruCache<>(0));
        assertThrows(IllegalArgumentException.class, () -> new BoundedLruCache<>(-1));
    }

    @Test
    void getRefreshesAccessOrderButContainsKeyDoesNot() {
        var cache = new BoundedLruCache<String, Integer>(2);
        cache.put("a", 1);
        cache.put("b", 2);
        assertEquals(1, cache.get("a"));
        assertTrue(cache.containsKey("b"));
        cache.put("c", 3);
        assertEquals(2, cache.size());
        assertFalse(cache.containsKey("b"));
        assertTrue(cache.containsKey("a"));
    }

    @Test
    void bothWriteOperationsRefreshExistingEntries() {
        var cache = new BoundedLruCache<String, Integer>(2);
        assertNull(cache.putIfAbsent("a", 1));
        cache.put("b", 2);
        assertEquals(1, cache.putIfAbsent("a", 9));
        cache.put("c", 3);
        assertFalse(cache.containsKey("b"));
        assertEquals(1, cache.get("a"));
        cache.put("c", 4);
        cache.put("d", 5);
        assertFalse(cache.containsKey("a"));
        assertEquals(4, cache.get("c"));
    }

    @Test
    void supportsNullMappingsAndReuseAfterClear() {
        var cache = new BoundedLruCache<String, String>(1);
        cache.put(null, null);
        assertTrue(cache.containsKey(null));
        assertNull(cache.putIfAbsent(null, "value"));
        assertEquals("value", cache.get(null));
        cache.clear();
        assertEquals(0, cache.size());
        assertNull(cache.get(null));
        cache.put("new", "entry");
        assertEquals("entry", cache.get("new"));
    }
}
