package com.y271727uy.computatio.api.spatial;

/**
 * Primitive-coordinate callback receiving {@code (x, y, z, value)} without allocating wrapper objects.
 *
 * <p>中文：直接接收原始坐标 {@code (x, y, z, value)} 的回调接口，避免查询热路径分配包装对象。</p>
 */
@FunctionalInterface
public interface SpatialConsumer3i<V> {
    void accept(int x, int y, int z, V value);
}
